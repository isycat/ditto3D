"""Own one temporary browser tree for the duration of a smoke check."""

import os
import signal
import subprocess
import threading
import time
from contextlib import contextmanager


@contextmanager
def browser_tree(command, timeout=120):
    launch = _windows_tree if os.name == "nt" else _posix_tree
    with launch(command) as stop:
        expired = threading.Event()

        def expire():
            expired.set()
            stop()

        timer = threading.Timer(timeout, expire)
        timer.daemon = True
        timer.start()
        try:
            yield
        finally:
            timer.cancel()
            timer.join()
            if expired.is_set():
                raise TimeoutError(f"Browser check exceeded {timeout} seconds")


@contextmanager
def _posix_tree(command):
    import fcntl
    import tempfile
    from pathlib import Path

    lock = Path(tempfile.gettempdir()) / f"ditto3d-browser-{os.getuid()}.lock"
    with lock.open("a") as handle:
        try:
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            raise RuntimeError("A ditto3D browser check is already running") from error
        process = subprocess.Popen(command, start_new_session=True, stdout=subprocess.DEVNULL,
                                   stderr=subprocess.DEVNULL)

        def stop():
            # Keep the leader unreaped until after signalling its private group.
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass

        try:
            yield stop
        finally:
            stop()
            process.wait(timeout=5)


@contextmanager
def _windows_tree(command):
    import ctypes as c
    from ctypes import wintypes as w
    import _winapi

    process_limit = 24

    class ProcessList(c.Structure):
        _fields_ = [("assigned", w.DWORD), ("count", w.DWORD), ("ids", c.c_size_t * process_limit)]

    class BasicLimits(c.Structure):
        _fields_ = [
            ("process_time", c.c_longlong), ("job_time", c.c_longlong), ("flags", w.DWORD),
            ("min_working_set", c.c_size_t), ("max_working_set", c.c_size_t),
            ("active_processes", w.DWORD), ("affinity", c.c_size_t),
            ("priority", w.DWORD), ("scheduling", w.DWORD),
        ]

    class ExtendedLimits(c.Structure):
        _fields_ = [
            ("basic", BasicLimits), ("io_counters", c.c_ulonglong * 6),
            ("process_memory", c.c_size_t), ("job_memory", c.c_size_t),
            ("peak_process_memory", c.c_size_t), ("peak_job_memory", c.c_size_t),
        ]

    class Accounting(c.Structure):
        _fields_ = [
            ("times", c.c_longlong * 4), ("page_faults", w.DWORD), ("total", w.DWORD),
            ("active", w.DWORD), ("terminated", w.DWORD),
        ]

    kernel = c.WinDLL("kernel32", use_last_error=True)

    def api(name, result, *args):
        fn = getattr(kernel, name)
        fn.argtypes = args
        fn.restype = result
        return fn

    create = api("CreateJobObjectW", w.HANDLE, w.LPVOID, w.LPCWSTR)
    configure = api("SetInformationJobObject", w.BOOL, w.HANDLE, c.c_int, w.LPVOID, w.DWORD)
    query = api("QueryInformationJobObject", w.BOOL, w.HANDLE, c.c_int, w.LPVOID, w.DWORD, w.LPVOID)
    assign = api("AssignProcessToJobObject", w.BOOL, w.HANDLE, w.HANDLE)
    terminate = api("TerminateJobObject", w.BOOL, w.HANDLE, w.UINT)
    resume = api("ResumeThread", w.DWORD, w.HANDLE)
    open_process = api("OpenProcess", w.HANDLE, w.DWORD, w.BOOL, w.DWORD)
    synchronize = 0x100000
    process_id_list = 3
    already_exists = 183
    basic_accounting_information = 1
    extended_limit_information = 9
    kill_on_close, job_memory, active_process = 0x2000, 0x200, 0x8
    create_suspended = 0x4

    # A named, non-inheritable job also excludes concurrent runs across checkouts.
    c.set_last_error(0)
    job = create(None, r"Local\ditto3D-BrowserCheck")
    if not job:
        raise c.WinError(c.get_last_error())
    try:
        if c.get_last_error() == already_exists:
            raise RuntimeError("A ditto3D browser check is already running")
        limits = ExtendedLimits()
        limits.basic.flags = kill_on_close | job_memory | active_process
        limits.basic.active_processes = process_limit
        limits.job_memory = 2 * 1024**3
        if not configure(job, extended_limit_information, c.byref(limits), c.sizeof(limits)):
            raise c.WinError(c.get_last_error())

        def stop():
            # Job accounting can reach zero before Windows releases file locks.
            # Hold wait-only handles while terminating the job, never kill by PID.
            members = ProcessList()
            handles = []
            try:
                try:
                    if not query(job, process_id_list, c.byref(members), c.sizeof(members), None):
                        raise c.WinError(c.get_last_error())
                    for pid in members.ids[:members.count]:
                        handle = open_process(synchronize, False, pid)
                        if handle:
                            handles.append(handle)
                finally:
                    if not terminate(job, 1):
                        raise c.WinError(c.get_last_error())
                if handles and _winapi.WaitForMultipleObjects(handles, True, 5000) != _winapi.WAIT_OBJECT_0:
                    raise TimeoutError("Browser processes did not exit within five seconds")
            finally:
                for handle in handles:
                    _winapi.CloseHandle(handle)

        # Chromium starts helpers immediately. Never run its first instruction
        # until Windows has attached the entire future process tree to the job.
        process, thread, _, _ = _winapi.CreateProcess(
            command[0], subprocess.list2cmdline(command), None, None, False,
            create_suspended | subprocess.CREATE_NO_WINDOW, None, None, subprocess.STARTUPINFO(),
        )
        try:
            if not assign(job, process):
                error = c.WinError(c.get_last_error())
                _winapi.TerminateProcess(process, 1)
                raise error
            if resume(thread) == 0xffffffff:
                raise c.WinError(c.get_last_error())
            try:
                yield stop
            finally:
                stop()
                deadline = time.monotonic() + 5
                counts = Accounting()
                while True:
                    if not query(job, basic_accounting_information, c.byref(counts), c.sizeof(counts), None):
                        raise c.WinError(c.get_last_error())
                    if not counts.active:
                        break
                    if time.monotonic() >= deadline:
                        raise TimeoutError(f"{counts.active} browser processes still exiting")
                    time.sleep(0.05)
        finally:
            _winapi.CloseHandle(thread)
            _winapi.CloseHandle(process)
    finally:
        _winapi.CloseHandle(job)
