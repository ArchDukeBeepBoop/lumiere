import Foundation

/// What the backup folders hold, read in one go.
///
/// Reading waits on the disk, and a sleeping one takes many seconds to answer,
/// so `read` is never called on the main thread. The menu did, on every redraw,
/// and opening it to quit froze the app until it was forced (2026-12-25).
public struct BackupListing: Sendable {
    public struct Backup: Identifiable, Sendable, Equatable {
        public let url: URL
        public let date: Date
        /// From the second folder rather than the first.
        public let onMirror: Bool
        public var id: URL { url }
    }

    public struct Mirror: Sendable, Equatable {
        public let name: String
        public let newest: Date?
        public let attached: Bool
    }

    /// Both folders, newest first. A copy in both is listed once, from the first.
    public let backups: [Backup]
    public let mirror: Mirror?
    /// Copies made by hand beside the live database.
    public let old: [OldCopies.Copy]

    public func health(now: Date) -> BackupHealth {
        BackupHealth.summarize(newest: backups.first { !$0.onMirror }?.date,
                               mirror: mirror.map { ($0.name, $0.newest, $0.attached) }, now: now)
    }

    public static func read(backupDir: URL, mirrorPath: String?, dataDir: URL) -> BackupListing {
        let first = copies(in: backupDir, onMirror: false)
        let folder = mirrorPath.map { URL(fileURLWithPath: $0, isDirectory: true) }
        let second = folder.map { copies(in: $0, onMirror: true) } ?? []
        let names = Set(first.map(\.url.lastPathComponent))
        return BackupListing(
            backups: (first + second.filter { !names.contains($0.url.lastPathComponent) }).sorted { $0.date > $1.date },
            mirror: folder.map { mirror($0, newest: second.map(\.date).max()) },
            old: OldCopies.list(in: dataDir))
    }

    private static func mirror(_ folder: URL, newest: Date?) -> Mirror {
        // The volume's name says more than the folder's.
        let volume = folder.path.hasPrefix("/Volumes/")
            ? (try? folder.resourceValues(forKeys: [.volumeNameKey]))?.volumeName : nil
        return Mirror(name: volume ?? folder.lastPathComponent, newest: newest,
                      attached: FileManager.default.fileExists(atPath: folder.path))
    }

    private static func copies(in folder: URL, onMirror: Bool) -> [Backup] {
        let files = (try? FileManager.default.contentsOfDirectory(
            at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        return files.filter { $0.lastPathComponent.hasPrefix("library-") && $0.pathExtension == "db" }.compactMap { url in
            (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
                .map { Backup(url: url, date: $0, onMirror: onMirror) }
        }
    }
}
