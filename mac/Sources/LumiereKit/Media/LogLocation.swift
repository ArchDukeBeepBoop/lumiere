import Foundation

/// Where the app's diagnostic log lives: `~/Library/Application Support/Lumiere/logs`.
///
/// It was `~/Library/Logs/Lumiere` until 2026-11-16, when a cleaner (PureMac)
/// emptied `~/Library/Logs` and took it — the record of what the app did that is
/// read instead of opening it, and every home-screen timing in it. Cleaners leave
/// Application Support alone; the server keeps its own log there for the same
/// reason, and the app's database already lives beside this folder.
public enum LogLocation {
    public static func directory(home: URL) -> URL {
        home.appendingPathComponent("Library/Application Support/Lumiere/logs", isDirectory: true)
    }

    /// Where it lived before.
    public static func legacyDirectory(home: URL) -> URL {
        home.appendingPathComponent("Library/Logs/Lumiere", isDirectory: true)
    }

    /// Brings a log left in the old place across: each file only where the new
    /// place has none, so nothing already written there is replaced. The old
    /// folder goes once it is empty.
    public static func adoptLegacyLog(home: URL) {
        let files = FileManager.default
        let old = legacyDirectory(home: home)
        guard files.fileExists(atPath: old.path) else { return }
        let new = directory(home: home)
        try? files.createDirectory(at: new, withIntermediateDirectories: true)
        for name in ["lumiere.log", "lumiere.log.1"] {
            let from = old.appendingPathComponent(name)
            let to = new.appendingPathComponent(name)
            if files.fileExists(atPath: from.path), !files.fileExists(atPath: to.path) {
                try? files.moveItem(at: from, to: to)
            }
        }
        if (try? files.contentsOfDirectory(atPath: old.path))?.isEmpty == true {
            try? files.removeItem(at: old)
        }
    }
}
