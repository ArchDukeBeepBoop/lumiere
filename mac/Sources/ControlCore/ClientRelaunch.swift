import Foundation

/// Closing the client while the menu icon stays: the app ends, and starts again as the menu
/// alone. A new process is the only one sure to hold nothing of the old: no library, no
/// connection to the server, no memory it did not give back.
public enum ClientRelaunch {
    /// Waits for the app to be gone, so that two never run at once, then opens it to the menu
    /// bar. An app that is still there after ten seconds was kept open, and is left alone.
    private static let script = """
        n=0
        while /bin/kill -0 "$1" 2>/dev/null; do
            n=$((n+1)); [ "$n" -gt 100 ] && exit 1
            /bin/sleep 0.1
        done
        exec "$3" -g "$2" --args --background
        """

    public static func process(waitingFor pid: Int32, app: URL, opener: String = "/usr/bin/open") -> Process {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: "/bin/sh", isDirectory: false)
        process.arguments = ["-c", script, "sh", String(pid), app.path, opener]
        process.standardOutput = FileHandle.nullDevice
        process.standardError = FileHandle.nullDevice
        return process
    }
}
