import Foundation
import os

/// The app's running notes: to standard error as always, and to a small file
/// that outlives the session.
///
/// Standard error goes nowhere when the app is opened from the Dock, so every
/// timing and every sync note it wrote was lost the moment it was written —
/// and the only way to read one was to launch the app from a terminal, which is
/// no use for "how slow was the home screen yesterday". The file is
/// `lumiere.log` in `LogLocation`'s folder (Application Support, where cleaners
/// leave it alone), rotated at 2 MB with one old copy kept, so it never grows
/// past 4 MB. It stays on this Mac.
public enum Diagnostics {
    /// The Mac's own time, with its offset — "2026-12-01T08:05:12-05:00" — as
    /// the server's log writes it. It was UTC ("…13:05:12Z"), five hours off
    /// the clock on the wall, and every reading had to be converted by hand.
    /// Still ISO 8601, so lines sort and parse as before.
    public static func stamp(_ date: Date, zone: TimeZone = .current) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.timeZone = zone
        return formatter.string(from: date)
    }


    public static func log(_ message: String) {
        let message = redacted(message, hiding: hidden.withLock { $0 })
        guard let data = (message + "\n").data(using: .utf8) else { return }
        FileHandle.standardError.write(data)
        writer.append(message)
    }

    /// What a private library is written as instead of its name.
    public static let hiddenName = "(a private library)"

    /// The private libraries' names, which no line may carry: "[sync] starting
    /// <name>" named each one on every sync (2026-12-14). Set by the app whenever
    /// its libraries or its private set change.
    public static func hide(names: some Sequence<String>) {
        let kept = Set(names.filter { $0.count >= 2 })
        hidden.withLock { $0 = kept }
    }

    /// `message` as the log may keep it: no private library's name, longest first so a
    /// name that contains another is hidden whole; no file's name or place; and of an
    /// address, only its server. Errors carry all three without being asked: a search
    /// that fails has the words searched for in its address.
    public static func redacted(_ message: String, hiding names: Set<String>) -> String {
        let named = names.sorted { $0.count > $1.count }.reduce(message) {
            $0.replacingOccurrences(of: $1, with: hiddenName)
        }
        guard named.contains("/") || named.contains("“") else { return named }
        return places.reduce(named) {
            $0.replacingOccurrences(of: $1.found, with: $1.kept, options: .regularExpression)
        }
    }

    private static let places: [(found: String, kept: String)] = [
        (#"\b(https?|rtsp|rtmp|mms)://(?:[^/\s@"]*@)?([^/\s?#",)}\]]+)[^\s",)}\]]*"#, "$1://$2/…"),
        (#"file://[^\s",)}\]]*"#, "(a file)"),
        ("“[^”]*”", "(a name)"),
        // In quotes a path ends with them. Without, nothing says where a name with
        // spaces in it stops, so the rest of the line goes too.
        (#"(["'])(?:~|/(?:Volumes|Users|private|var|tmp))/.*?\1"#, "(a file)"),
        (#"(?:~|(?<![\w/])/(?:Volumes|Users|private|var|tmp))/.*"#, "(a file)"),
    ]

    private static let hidden = OSAllocatedUnfairLock(initialState: Set<String>())

    /// Where the file lives, for Settings and for anyone reading it.
    public static var fileURL: URL { writer.url }

    private static let writer = LogFile()
}

/// Appends on a serial queue, so a burst of notes from several tasks never
/// interleaves mid-line and never holds up the caller.
private final class LogFile: @unchecked Sendable {
    // @unchecked: every mutable touch happens on `queue`.
    let url: URL
    private let queue = DispatchQueue(label: "lumiere.diagnostics", qos: .utility)
    private let limit = 2 * 1024 * 1024
    private var handle: FileHandle?

    init() {
        // The test suite writes notes too; they belong nowhere near the real log.
        // `contains`: its parts run side by side as LumiereTests1, 2, 3 and 4.
        let isTest = ProcessInfo.processInfo.processName.contains("Tests")
        let home = FileManager.default.homeDirectoryForCurrentUser
        let dir = isTest
            ? FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-test-logs")
            : LogLocation.directory(home: home)
        url = dir.appendingPathComponent("lumiere.log")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        // Before the first line is written, so the old log continues rather than
        // being left behind beside a new one.
        if !isTest { LogLocation.adoptLegacyLog(home: home) }
    }

    func append(_ message: String) {
        let stamp = Diagnostics.stamp(Date())
        queue.async { [self] in
            if handle == nil {
                if !FileManager.default.fileExists(atPath: url.path) {
                    FileManager.default.createFile(atPath: url.path, contents: nil)
                }
                handle = try? FileHandle(forWritingTo: url)
                _ = try? handle?.seekToEnd()
            }
            guard let handle, let data = "\(stamp) \(message)\n".data(using: .utf8) else { return }
            try? handle.write(contentsOf: data)
            if let size = try? handle.offset(), size > limit { rotate() }
        }
    }

    private func rotate() {
        try? handle?.close()
        handle = nil
        let old = url.appendingPathExtension("1")
        try? FileManager.default.removeItem(at: old)
        try? FileManager.default.moveItem(at: url, to: old)
    }
}
