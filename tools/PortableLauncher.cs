using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

// ditto3D standalone portable launcher for Windows.
// Unpacks the bundled app image + JDK 25 runtime once into %LOCALAPPDATA%\ditto3D\builds\<id>
// (never beside ditto3D.exe), displays the matching OpeningCard splash immediately while unpacking,
// and launches the JVM in-process via jli.dll so taskbar icon, grouping, and splash handoff work natively.
static class PortableLauncher {
    const string Magic = "D3DPK001";
    const int IdBytes = 64;
    const int TrailerBytes = IdBytes + 8 + 8;
    static readonly DateTime FixedTime = new DateTime(2020, 1, 1, 0, 0, 0, DateTimeKind.Utc);

    [UnmanagedFunctionPointer(CallingConvention.Cdecl)]
    delegate int JliLaunch(int argc, IntPtr argv, int jargc, IntPtr jargv, int appclassc, IntPtr appclassv,
        string fullversion, string dotversion, string pname, string lname,
        byte javaargs, byte cpwildcard, byte javaw, int ergo);

    [DllImport("kernel32", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr LoadLibraryEx(string path, IntPtr file, uint flags);

    [DllImport("kernel32", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool SetDllDirectory(string lpPathName);

    [DllImport("kernel32", CharSet = CharSet.Ansi, SetLastError = true)]
    static extern IntPtr GetProcAddress(IntPtr module, string name);

    [DllImport("user32")]
    static extern bool SetProcessDPIAware();

    [STAThread]
    static int Main(string[] args) {
        try {
            try { SetProcessDPIAware(); } catch { }
            string exe = Process.GetCurrentProcess().MainModule.FileName;
            string id;
            long zipStart, zipLength;
            ReadTrailer(exe, out id, out zipStart, out zipLength);

            bool quiet = IsQuietRun(args);
            NativeSplash splash = quiet ? null : NativeSplash.TryStart();
            try {
                string cache = Environment.GetEnvironmentVariable("DITTO3D_CACHE");
                if (string.IsNullOrEmpty(cache)) {
                    cache = Path.Combine(
                        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                        "ditto3D",
                        "builds");
                }
                string home = Path.Combine(cache, id);
                if (!Directory.Exists(home)) {
                    Unpack(exe, zipStart, zipLength, cache, home);
                }
                try { Directory.SetLastWriteTimeUtc(home, DateTime.UtcNow); } catch { }
                ForgetOldBuilds(cache, id);
                if (args.Length == 1 && args[0] == "--unpack") {
                    if (splash != null) splash.Close();
                    return 0;
                }
                if (splash != null) splash.Close();
                return Launch(exe, home, args, quiet);
            } finally {
                if (splash != null) splash.Close();
            }
        } catch (Exception e) {
            if (IsQuietRun(args)) {
                Console.Error.WriteLine("ditto3D could not start: " + e.Message);
            } else {
                MessageBox.Show("ditto3D could not start: " + e.Message, "ditto3D", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
            return 1;
        }
    }

    static bool IsQuietRun(string[] args) {
        bool testSplash = false;
        foreach (string a in args) {
            if (a == "--test-splash") testSplash = true;
        }
        if (testSplash) return false;
        foreach (string a in args) {
            if (a == "--smoke" || a == "--capture" || a == "--ui-capture" || a == "--off-screen" || a == "--write-splash" || a == "--unpack") {
                return true;
            }
        }
        return false;
    }

    static void ReadTrailer(string exe, out string id, out long zipStart, out long zipLength) {
        using (var f = new FileStream(exe, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete)) {
            if (f.Length < TrailerBytes) throw new InvalidDataException("this exe carries no app");
            var t = new byte[TrailerBytes];
            f.Seek(-TrailerBytes, SeekOrigin.End);
            ReadFully(f, t);
            if (Encoding.ASCII.GetString(t, IdBytes + 8, 8) != Magic) throw new InvalidDataException("this exe carries no app");
            id = Encoding.UTF8.GetString(t, 0, IdBytes).TrimEnd('\0');
            zipLength = BitConverter.ToInt64(t, IdBytes);
            zipStart = f.Length - TrailerBytes - zipLength;
            if (id.Length == 0 || zipStart < 0 || id.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0) {
                throw new InvalidDataException("the app in this exe is damaged");
            }
        }
    }

    static void Unpack(string exe, long zipStart, long zipLength, string cache, string home) {
        Directory.CreateDirectory(cache);
        string partial = home + ".partial-" + Process.GetCurrentProcess().Id;
        if (Directory.Exists(partial)) Directory.Delete(partial, true);
        using (var f = new FileStream(exe, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
        using (var zip = new ZipArchive(new WindowStream(f, zipStart, zipLength), ZipArchiveMode.Read)) {
            string root = Path.GetFullPath(partial) + Path.DirectorySeparatorChar;
            foreach (var entry in zip.Entries) {
                string target = Path.GetFullPath(Path.Combine(partial, entry.FullName));
                if (!target.StartsWith(root, StringComparison.OrdinalIgnoreCase)) {
                    throw new InvalidDataException("the app in this exe is damaged");
                }
                if (entry.FullName.EndsWith("/")) {
                    Directory.CreateDirectory(target);
                    continue;
                }
                Directory.CreateDirectory(Path.GetDirectoryName(target));
                entry.ExtractToFile(target);
                File.SetLastWriteTimeUtc(target, FixedTime);
            }
        }
        try {
            Directory.Move(partial, home);
        } catch (IOException) {
            if (!Directory.Exists(home)) throw;
            Directory.Delete(partial, true);
        }
    }

    static void ForgetOldBuilds(string cache, string id) {
        try {
            var builds = new DirectoryInfo(cache).GetDirectories()
                .Where(d => d.Name != id && !d.Name.Contains(".partial-") && !d.Name.StartsWith("gone-"))
                .OrderByDescending(d => d.LastWriteTimeUtc)
                .Skip(1);
            foreach (var d in builds) {
                string gone = Path.Combine(cache, "gone-" + d.Name);
                try {
                    d.MoveTo(gone);
                    Directory.Delete(gone, true);
                } catch { }
            }
        } catch { }
    }

    static int Launch(string exe, string home, string[] args, bool quiet) {
        var options = new List<string>();
        string main = null;
        foreach (var raw in File.ReadAllLines(Path.Combine(home, "ditto3D.launch"))) {
            string line = raw.Trim();
            if (line.Length == 0) continue;
            if (line.StartsWith("main=")) main = line.Substring(5);
            else options.Add(line.Replace("$HOME", home));
        }
        string javaHome = Path.Combine(home, "runtime");
        string bin = Path.Combine(javaHome, "bin");
        string serverBin = Path.Combine(bin, "server");
        // Ensure bundled JDK 25 DLLs (java.dll, splashscreen.dll, awt.dll, jvm.dll) always win over any JDK on system PATH.
        SetDllDirectory(bin);
        string existingPath = Environment.GetEnvironmentVariable("PATH") ?? "";
        Environment.SetEnvironmentVariable("PATH", bin + ";" + serverBin + ";" + existingPath);

        string system = Environment.GetFolderPath(Environment.SpecialFolder.System);
        string windows = Environment.GetFolderPath(Environment.SpecialFolder.Windows);
        var argv = new List<string> { Path.Combine(bin, "java.exe") };
        argv.Add("-Djava.library.path=" + string.Join(";", new[] {
            bin,
            serverBin,
            Path.Combine(home, "app", "native"),
            Path.Combine(home, "app", "jna"),
            system,
            windows,
            existingPath
        }));
        argv.Add("-Dditto3d.exe=" + exe);
        if (!quiet) {
            string splashPng = Path.Combine(home, "app", "splash.png");
            if (File.Exists(splashPng)) {
                argv.Add("-splash:" + splashPng);
            }
        }
        argv.AddRange(options);
        argv.Add(main);
        argv.AddRange(args);

        IntPtr jli = LoadLibraryEx(Path.Combine(bin, "jli.dll"), IntPtr.Zero, 0x00000008);
        if (jli == IntPtr.Zero) throw new IOException("could not load jli.dll (error " + Marshal.GetLastWin32Error() + ")");
        IntPtr entry = GetProcAddress(jli, "JLI_Launch");
        if (entry == IntPtr.Zero) throw new IOException("the Java runtime has no JLI_Launch");
        var launch = (JliLaunch)Marshal.GetDelegateForFunctionPointer(entry, typeof(JliLaunch));
        var strings = argv.Select(a => Marshal.StringToHGlobalAnsi(a)).ToArray();
        IntPtr array = Marshal.AllocHGlobal(IntPtr.Size * (strings.Length + 1));
        for (int i = 0; i < strings.Length; i++) Marshal.WriteIntPtr(array, i * IntPtr.Size, strings[i]);
        Marshal.WriteIntPtr(array, strings.Length * IntPtr.Size, IntPtr.Zero);
        return launch(strings.Length, array, 0, IntPtr.Zero, 0, IntPtr.Zero, "ditto3D", "0", "java", "java", 0, 1, 1, 0);
    }

    static void ReadFully(Stream s, byte[] b) {
        int n = 0;
        while (n < b.Length) {
            int r = s.Read(b, n, b.Length - n);
            if (r <= 0) throw new EndOfStreamException();
            n += r;
        }
    }

    sealed class WindowStream : Stream {
        readonly Stream inner;
        readonly long start, length;
        long position;

        public WindowStream(Stream inner, long start, long length) {
            this.inner = inner;
            this.start = start;
            this.length = length;
        }

        public override bool CanRead { get { return true; } }
        public override bool CanSeek { get { return true; } }
        public override bool CanWrite { get { return false; } }
        public override long Length { get { return length; } }
        public override long Position { get { return position; } set { position = value; } }
        public override void Flush() { }

        public override int Read(byte[] buffer, int offset, int count) {
            long left = length - position;
            if (left <= 0) return 0;
            if (count > left) count = (int)left;
            inner.Seek(start + position, SeekOrigin.Begin);
            int r = inner.Read(buffer, offset, count);
            position += r;
            return r;
        }

        public override long Seek(long offset, SeekOrigin origin) {
            position = origin == SeekOrigin.Begin ? offset : origin == SeekOrigin.Current ? position + offset : length + offset;
            return position;
        }

        public override void SetLength(long value) { throw new NotSupportedException(); }
        public override void Write(byte[] buffer, int offset, int count) { throw new NotSupportedException(); }
    }

    sealed class NativeSplash {
        Form form;
        readonly ManualResetEvent ready = new ManualResetEvent(false);
        volatile bool closed;

        public static NativeSplash TryStart() {
            try {
                Stream res = Assembly.GetExecutingAssembly().GetManifestResourceStream("splash.png");
                if (res == null) return null;
                var bmp = new Bitmap(res);
                var splash = new NativeSplash();
                var thread = new Thread(() => {
                    try {
                        splash.form = new LayeredSplashForm(bmp);
                        splash.form.Shown += (s, e) => splash.ready.Set();
                        Application.Run(splash.form);
                    } catch {
                        splash.ready.Set();
                    } finally {
                        bmp.Dispose();
                    }
                });
                thread.SetApartmentState(ApartmentState.STA);
                thread.IsBackground = true;
                thread.Start();
                splash.ready.WaitOne(1500);
                return splash;
            } catch {
                return null;
            }
        }

        public void Close() {
            if (closed) return;
            closed = true;
            try {
                var f = form;
                if (f != null && f.IsHandleCreated) {
                    f.BeginInvoke(new Action(() => { try { f.Close(); } catch { } }));
                }
            } catch { }
        }
    }

    sealed class LayeredSplashForm : Form {
        const int WS_EX_LAYERED = 0x80000;
        const int WS_EX_TOOLWINDOW = 0x80;
        const int WS_EX_TOPMOST = 0x8;
        const byte AC_SRC_OVER = 0;
        const byte AC_SRC_ALPHA = 1;
        const int ULW_ALPHA = 2;

        [StructLayout(LayoutKind.Sequential)]
        struct POINT { public int x, y; public POINT(int x, int y) { this.x = x; this.y = y; } }

        [StructLayout(LayoutKind.Sequential)]
        struct SIZE { public int cx, cy; public SIZE(int cx, int cy) { this.cx = cx; this.cy = cy; } }

        [StructLayout(LayoutKind.Sequential, Pack = 1)]
        struct BLENDFUNCTION { public byte BlendOp, BlendFlags, SourceConstantAlpha, AlphaFormat; }

        [DllImport("user32")] static extern IntPtr GetDC(IntPtr hWnd);
        [DllImport("user32")] static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);
        [DllImport("gdi32")] static extern IntPtr CreateCompatibleDC(IntPtr hDC);
        [DllImport("gdi32")] static extern bool DeleteDC(IntPtr hdc);
        [DllImport("gdi32")] static extern IntPtr SelectObject(IntPtr hDC, IntPtr hObject);
        [DllImport("gdi32")] static extern bool DeleteObject(IntPtr hObject);
        [DllImport("user32")] static extern bool UpdateLayeredWindow(IntPtr hwnd, IntPtr hdcDst, ref POINT pptDst, ref SIZE psize, IntPtr hdcSrc, ref POINT pptSrc, int crKey, ref BLENDFUNCTION pblend, int dwFlags);

        readonly Bitmap bitmap;

        public LayeredSplashForm(Bitmap bitmap) {
            this.bitmap = bitmap;
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.CenterScreen;
            Size = bitmap.Size;
            TopMost = true;
        }

        protected override CreateParams CreateParams {
            get {
                CreateParams cp = base.CreateParams;
                cp.ExStyle |= WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_TOPMOST;
                return cp;
            }
        }

        protected override void OnHandleCreated(EventArgs e) {
            base.OnHandleCreated(e);
            ApplyBitmap();
        }

        void ApplyBitmap() {
            IntPtr screenDc = GetDC(IntPtr.Zero);
            IntPtr memDc = CreateCompatibleDC(screenDc);
            IntPtr hBitmap = IntPtr.Zero;
            IntPtr oldBitmap = IntPtr.Zero;
            try {
                hBitmap = bitmap.GetHbitmap(Color.FromArgb(0));
                oldBitmap = SelectObject(memDc, hBitmap);
                var size = new SIZE(bitmap.Width, bitmap.Height);
                var src = new POINT(0, 0);
                var screen = Screen.PrimaryScreen.WorkingArea;
                var dst = new POINT(
                    screen.Left + (screen.Width - bitmap.Width) / 2,
                    screen.Top + (screen.Height - bitmap.Height) / 2);
                var blend = new BLENDFUNCTION {
                    BlendOp = AC_SRC_OVER,
                    BlendFlags = 0,
                    SourceConstantAlpha = 255,
                    AlphaFormat = AC_SRC_ALPHA
                };
                UpdateLayeredWindow(Handle, screenDc, ref dst, ref size, memDc, ref src, 0, ref blend, ULW_ALPHA);
            } finally {
                ReleaseDC(IntPtr.Zero, screenDc);
                if (hBitmap != IntPtr.Zero) {
                    SelectObject(memDc, oldBitmap);
                    DeleteObject(hBitmap);
                }
                DeleteDC(memDc);
            }
        }
    }
}
