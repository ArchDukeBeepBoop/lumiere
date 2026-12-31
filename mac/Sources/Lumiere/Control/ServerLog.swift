import AppKit

/// The server's log, in Console: where a Mac keeps logs, and what it opens them in.
@MainActor
enum ServerLog {
    static func show() {
        let log = LibraryMonitor.logFile
        let console = URL(fileURLWithPath: "/System/Applications/Utilities/Console.app", isDirectory: true)
        guard FileManager.default.fileExists(atPath: log.path) else {
            NSWorkspace.shared.open(log.deletingLastPathComponent())
            return
        }
        NSWorkspace.shared.open([log], withApplicationAt: console, configuration: NSWorkspace.OpenConfiguration())
    }
}
