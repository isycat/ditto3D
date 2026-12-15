"""Containment regression checks using short-lived Python helpers, without a browser."""

import os
import sys
import tempfile
import time
import unittest
from pathlib import Path

from browser_process import browser_tree


@unittest.skipUnless(os.name == "nt", "Windows Job Object checks")
class BrowserJobTest(unittest.TestCase):
    def test_descendant_released_on_failure(self):
        # Windows refuses to delete a file while this child holds it open.
        child = "import sys,time; f=open(sys.argv[1],'x'); time.sleep(10)"
        parent = (
            "import subprocess,sys,time; "
            "subprocess.Popen([sys.executable,'-I','-S','-c',sys.argv[1],sys.argv[2]]); "
            "time.sleep(10)"
        )
        with tempfile.TemporaryDirectory() as folder:
            marker = Path(folder) / "child"
            command = [sys.executable, "-I", "-S", "-c", parent, child, str(marker)]
            with self.assertRaisesRegex(ValueError, "simulated failure"):
                with browser_tree(command):
                    deadline = time.monotonic() + 4
                    while not marker.exists() and time.monotonic() < deadline:
                        time.sleep(0.05)
                    self.assertTrue(marker.exists())
                    raise ValueError("simulated failure")
            marker.unlink()

    def test_timeout_releases_file_before_context_exit(self):
        helper = "import sys,time; f=open(sys.argv[1],'x'); time.sleep(10)"
        with tempfile.TemporaryDirectory() as folder:
            marker = Path(folder) / "watchdog"
            command = [sys.executable, "-I", "-S", "-c", helper, str(marker)]
            released = False
            with self.assertRaisesRegex(TimeoutError, "exceeded"):
                with browser_tree(command, timeout=2):
                    deadline = time.monotonic() + 4
                    while time.monotonic() < deadline:
                        try:
                            marker.unlink()
                            released = True
                            break
                        except (FileNotFoundError, PermissionError):
                            time.sleep(0.05)
            self.assertTrue(released)

    def test_overlap_and_reuse(self):
        command = [sys.executable, "-I", "-S", "-c", "import time; time.sleep(10)"]
        with browser_tree(command):
            with self.assertRaisesRegex(RuntimeError, "already running"):
                with browser_tree(command):
                    self.fail("Concurrent launch succeeded")
        with browser_tree(command):
            pass


if __name__ == "__main__":
    unittest.main()
