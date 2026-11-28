using System;
using System.Threading;
using Windows.Foundation;
using Windows.Media.Control;

class Test {
    static void Main() {
        var op = GlobalSystemMediaTransportControlsSessionManager.RequestAsync();
        while (op.Status == AsyncStatus.Started) Thread.Sleep(50);
        var mgr = op.GetResults();
        var cur = mgr.GetCurrentSession();
        Console.WriteLine("Current: " + (cur != null ? cur.SourceAppUserModelId : "null"));
        var list = mgr.GetSessions();
        Console.WriteLine("Count: " + list.Count);
        foreach (var s in list) {
            Console.WriteLine("Session: " + s.SourceAppUserModelId);
        }
    }
}
