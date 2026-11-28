using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using Windows.Foundation;
using Windows.Media.Control;
using Windows.Storage.Streams;

class SmtcBridge {
    private static string _lastThumbKey = "";

    [DllImport("user32.dll")]
    private static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

    [DllImport("user32.dll")]
    private static extern bool IsWindowVisible(IntPtr hWnd);

    private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);
    private const int SW_SHOWMINNOACTIVE = 7;

    static T WaitOp<T>(IAsyncOperation<T> op) {
        if (op.Status == AsyncStatus.Started) {
            using (var ev = new ManualResetEventSlim(false)) {
                op.Completed = delegate { ev.Set(); };
                ev.Wait(3000);
            }
        }
        return op.Status == AsyncStatus.Completed ? op.GetResults() : default(T);
    }

    static byte[] ReadThumb(IRandomAccessStreamReference thumbRef) {
        if (thumbRef == null) return null;
        using (var stream = WaitOp(thumbRef.OpenReadAsync())) {
            if (stream == null) return null;
            uint size = (uint)stream.Size;
            if (size == 0 || size > 4 * 1024 * 1024) return null;
            using (var input = stream.GetInputStreamAt(0))
            using (var reader = new DataReader(input)) {
                WaitOp(reader.LoadAsync(size));
                var bytes = new byte[size];
                reader.ReadBytes(bytes);
                return bytes;
            }
        }
    }

    static string Escape(string s) {
        if (s == null) return "";
        var sb = new StringBuilder(s.Length + 8);
        foreach (char c in s) {
            if (c == '\\') sb.Append("\\\\");
            else if (c == '"') sb.Append("\\\"");
            else if (c == '\n' || c == '\r' || c == '\t' || c < 32) sb.Append(' ');
            else sb.Append(c);
        }
        return sb.ToString();
    }

    static bool IsSpotifyProcessRunning() {
        try {
            return Process.GetProcessesByName("Spotify").Length > 0;
        } catch {
            return false;
        }
    }

    static string FindSpotifyExe() {
        string local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
        string storeAlias = Path.Combine(local, "Microsoft", "WindowsApps", "Spotify.exe");
        if (File.Exists(storeAlias)) return storeAlias;
        string classicExe = Path.Combine(appData, "Spotify", "Spotify.exe");
        if (File.Exists(classicExe)) return classicExe;
        return null;
    }

    static void MinimizeSpotifyWindows() {
        try {
            var pids = Process.GetProcessesByName("Spotify").Select(p => (uint)p.Id).ToHashSet();
            if (pids.Count == 0) return;
            EnumWindows((hWnd, lParam) => {
                if (!IsWindowVisible(hWnd)) return true;
                uint pid;
                GetWindowThreadProcessId(hWnd, out pid);
                if (pids.Contains(pid)) {
                    ShowWindow(hWnd, SW_SHOWMINNOACTIVE);
                }
                return true;
            }, IntPtr.Zero);
        } catch {}
    }

    static bool LaunchSpotifyBackground() {
        if (IsSpotifyProcessRunning()) return true;
        string exe = FindSpotifyExe();
        try {
            var psi = new ProcessStartInfo {
                FileName = exe ?? "spotify:",
                Arguments = exe != null ? "--minimized" : "",
                WindowStyle = ProcessWindowStyle.Minimized,
                UseShellExecute = true
            };
            Process.Start(psi);
        } catch {
            try {
                Process.Start(new ProcessStartInfo {
                    FileName = "spotify:",
                    WindowStyle = ProcessWindowStyle.Minimized,
                    UseShellExecute = true
                });
            } catch {
                return false;
            }
        }

        // Briefly keep any newly spawned Spotify window minimized in background
        for (int i = 0; i < 16; i++) {
            Thread.Sleep(200);
            MinimizeSpotifyWindows();
            if (IsSpotifyProcessRunning() && i >= 6) break;
        }
        return IsSpotifyProcessRunning();
    }

    static GlobalSystemMediaTransportControlsSession FindSession(GlobalSystemMediaTransportControlsSessionManager mgr, bool spotifyOnly) {
        var sessions = mgr.GetSessions();
        if (sessions == null) return null;
        var spotify = sessions.FirstOrDefault(s =>
            s.SourceAppUserModelId != null &&
            s.SourceAppUserModelId.IndexOf("Spotify", StringComparison.OrdinalIgnoreCase) >= 0);
        if (spotify != null) return spotify;
        return spotifyOnly ? null : mgr.GetCurrentSession();
    }

    static string HandleCommand(GlobalSystemMediaTransportControlsSessionManager mgr, string cmd, string thumbOut, bool spotifyOnly) {
        if (cmd == "launch-bg") {
            LaunchSpotifyBackground();
            Thread.Sleep(300);
        }

        bool running = IsSpotifyProcessRunning();
        var s = FindSession(mgr, spotifyOnly);
        if (s == null) {
            _lastThumbKey = "";
            return "{\"active\":false,\"isSpotify\":false,\"spotifyRunning\":" + (running ? "true" : "false") + "}";
        }

        if (cmd == "next") {
            WaitOp(s.TrySkipNextAsync());
            Thread.Sleep(110);
        } else if (cmd == "prev") {
            WaitOp(s.TrySkipPreviousAsync());
            Thread.Sleep(110);
        } else if (cmd == "toggle") {
            WaitOp(s.TryTogglePlayPauseAsync());
            Thread.Sleep(50);
        } else if (cmd == "play") {
            WaitOp(s.TryPlayAsync());
            Thread.Sleep(50);
        } else if (cmd == "pause") {
            WaitOp(s.TryPauseAsync());
            Thread.Sleep(50);
        } else if (cmd.StartsWith("seek:")) {
            long ms;
            if (long.TryParse(cmd.Substring(5), out ms) && ms >= 0) {
                WaitOp(s.TryChangePlaybackPositionAsync(ms * 10000L));
                Thread.Sleep(50);
            }
        }

        var props = WaitOp(s.TryGetMediaPropertiesAsync());
        var pb = s.GetPlaybackInfo();
        var tl = s.GetTimelineProperties();

        string title = props != null ? (props.Title ?? "") : "";
        string artist = props != null ? (props.Artist ?? "") : "";
        string album = props != null ? (props.AlbumTitle ?? "") : "";
        bool isSpotify = s.SourceAppUserModelId != null &&
            s.SourceAppUserModelId.IndexOf("Spotify", StringComparison.OrdinalIgnoreCase) >= 0;

        bool hasThumb = false;
        if (!string.IsNullOrEmpty(thumbOut)) {
            string trackKey = title + "\u0001" + artist + "\u0001" + album;
            if (trackKey != _lastThumbKey) {
                if (props != null && props.Thumbnail != null) {
                    try {
                        var bytes = ReadThumb(props.Thumbnail);
                        if (bytes != null && bytes.Length > 0) {
                            string dir = Path.GetDirectoryName(thumbOut);
                            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
                            string tmp = thumbOut + ".tmp";
                            File.WriteAllBytes(tmp, bytes);
                            if (File.Exists(thumbOut)) File.Delete(thumbOut);
                            File.Move(tmp, thumbOut);
                            hasThumb = true;
                            _lastThumbKey = trackKey;
                        }
                    } catch {
                        hasThumb = File.Exists(thumbOut);
                    }
                } else {
                    _lastThumbKey = trackKey;
                    try { if (File.Exists(thumbOut)) File.Delete(thumbOut); } catch {}
                }
            } else {
                hasThumb = File.Exists(thumbOut);
            }
        }

        string status = pb != null ? pb.PlaybackStatus.ToString() : "Closed";
        long rawPosMs = tl != null ? (long)tl.Position.TotalMilliseconds : 0L;
        long durMs = tl != null ? (long)tl.EndTime.TotalMilliseconds : 0L;
        long posMs = rawPosMs;

        // Adjust stale SMTC timeline snapshot using LastUpdatedTime when Playing
        if (tl != null && pb != null &&
            pb.PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing &&
            tl.LastUpdatedTime.Year > 2000) {
            long ageMs = (long)(DateTimeOffset.UtcNow - tl.LastUpdatedTime).TotalMilliseconds;
            if (ageMs > 0 && ageMs < 600000) {
                posMs = rawPosMs + ageMs;
            }
        }
        if (durMs > 0 && posMs > durMs) posMs = durMs;
        if (posMs < 0) posMs = 0;

        return "{\"active\":true"
            + ",\"spotifyRunning\":" + (running ? "true" : "false")
            + ",\"isSpotify\":" + (isSpotify ? "true" : "false")
            + ",\"app\":\"" + Escape(s.SourceAppUserModelId) + "\""
            + ",\"title\":\"" + Escape(title) + "\""
            + ",\"artist\":\"" + Escape(artist) + "\""
            + ",\"album\":\"" + Escape(album) + "\""
            + ",\"status\":\"" + Escape(status) + "\""
            + ",\"posMs\":" + posMs
            + ",\"durMs\":" + durMs
            + ",\"thumb\":" + (hasThumb ? "true" : "false")
            + "}";
    }

    static int Main(string[] args) {
        var utf8 = new UTF8Encoding(false);
        Console.InputEncoding = utf8;
        Console.OutputEncoding = utf8;

        string mode = args.Length > 0 ? args[0] : "state";
        string thumbOut = args.Length > 1 ? args[1] : null;
        bool spotifyOnly = args.Length > 2 && args[2] == "spotifyOnly";

        var mgr = WaitOp(GlobalSystemMediaTransportControlsSessionManager.RequestAsync());
        if (mgr == null) {
            Console.WriteLine("{\"active\":false,\"error\":\"smtc_unavailable\"}");
            return 1;
        }

        if (mode == "daemon") {
            Console.WriteLine("{\"ready\":true}");
            Console.Out.Flush();
            string line;
            while ((line = Console.ReadLine()) != null) {
                line = line.Trim();
                if (line.Length == 0) continue;
                if (line == "quit" || line == "exit") break;
                try {
                    Console.WriteLine(HandleCommand(mgr, line, thumbOut, spotifyOnly));
                } catch (Exception ex) {
                    Console.WriteLine("{\"active\":false,\"error\":\"" + Escape(ex.Message) + "\"}");
                }
                Console.Out.Flush();
            }
            return 0;
        }

        Console.WriteLine(HandleCommand(mgr, mode, thumbOut, spotifyOnly));
        return 0;
    }
}
