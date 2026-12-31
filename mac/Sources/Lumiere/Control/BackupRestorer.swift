import AppKit
import ControlCore
import Foundation

/// Putting the library back as it was on a given day.
///
/// The server keeps a week of daily copies of its database — the one file
/// holding what has been watched, which no rescan can rebuild. Copies are only
/// worth having if using one is simple, so this lists them by date and
/// restores one in place: the server stops, today's database is set aside
/// beside it (never deleted), the copy goes in, and the server starts again.
@MainActor
@Observable
final class BackupRestorer {

    typealias Backup = BackupListing.Backup

    /// Nil until the disks have answered once.
    private(set) var listing: BackupListing?
    var backups: [Backup] { listing?.backups ?? [] }
    private var isReading = false
    private(set) var message: String?

    static let dataDir = FileManager.default.homeDirectoryForCurrentUser
        .appendingPathComponent("Library/Application Support/LumiereServer")

    /// The daily copies' own folder — not inside `dataDir`, so whatever empties
    /// one does not empty the other. The server moves copies here from the old
    /// `backups/` beside the database on its first start.
    static let backupDir = FileManager.default.homeDirectoryForCurrentUser
        .appendingPathComponent("Library/Application Support/LumiereServer Backups")

    static let mirrorKey = "backupMirrorPath"

    /// The second folder chosen in Settings, ideally on another disk. A path, as
    /// a `URL` made from one asks the disk about it. See `BackupListing`.
    static var mirrorPath: String? { UserDefaults.standard.string(forKey: mirrorKey) }

    func note(_ text: String) { message = text }

    /// Off the main thread, one read at a time: a disk that never answers holds
    /// one, not the app. What was read before stays on screen meanwhile.
    func refresh() {
        guard !isReading else { return }
        isReading = true
        let backupDir = Self.backupDir, dataDir = Self.dataDir, mirror = Self.mirrorPath
        Task {
            listing = await Task.detached(priority: .userInitiated) {
                BackupListing.read(backupDir: backupDir, mirrorPath: mirror, dataDir: dataDir)
            }.value
            isReading = false
        }
    }

    /// How old the copies are, for the Restore row.
    var health: BackupHealth {
        listing?.health(now: Date()) ?? BackupHealth(text: "Checking…", brief: "Checking…", warning: false)
    }

    /// Asks, then restores.
    func restore(_ backup: Backup, server: ServerProcess) async {
        let alert = NSAlert()
        alert.messageText = "Restore the library from \(backup.date.formatted(date: .abbreviated, time: .shortened))?"
        alert.informativeText = "Watch history and changes since then will be undone. "
            + "Today's database is kept beside it as library.db.before-restore, so this "
            + "can be reversed by hand. The server restarts."
        alert.addButton(withTitle: "Restore")
        alert.addButton(withTitle: "Cancel")
        NSApp.activate(ignoringOtherApps: true)
        guard alert.runModal() == .alertFirstButtonReturn else { return }

        // A server that refused to start for want of a library is one to start
        // once the library is back.
        let wasRunning = server.state == .running || server.state == .starting
            || server.libraryMissing
        do {
            // A server still running would go on writing to the library it has open.
            guard await server.stopAndWait() else { throw BackupSwap.Failure.serverStillRunning }
            try BackupSwap.swap(in: backup.url, dataDir: Self.dataDir)
            message = "Restored from \(backup.date.formatted(date: .abbreviated, time: .shortened))."
        } catch {
            message = "Could not restore: \(error.localizedDescription)"
        }
        if wasRunning { server.start() }
    }
}
