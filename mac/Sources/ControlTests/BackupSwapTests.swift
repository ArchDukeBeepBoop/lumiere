import ControlCore
import Foundation

/// regression: only a failed copy was undone. A restore that failed while setting today's files
/// aside left the Mac with no library.
@MainActor
func restoresThatFail() throws {
    for (what, block) in [("setting the files aside", true), ("copying the backup", false)] {
        let dir = folder()
        write("today", dir.appendingPathComponent("library.db"))
        write("today-wal", dir.appendingPathComponent("library.db-wal"))
        var backup = dir.appendingPathComponent("library-2.db")
        if block {
            write("older", backup)
            // Something already has the name the write-ahead log is to be set aside under.
            for second in 0..<4 {
                let stamp = Date(timeIntervalSinceNow: Double(second))
                    .formatted(.iso8601.year().month().day().time(includingFractionalSeconds: false))
                    .replacingOccurrences(of: ":", with: "")
                write("taken", dir.appendingPathComponent("library.db.before-restore-\(stamp)-wal"))
            }
        } else {
            // Readable by itself, and not whole: the copy stops half way.
            backup = dir.appendingPathComponent("backup-folder")
            try FileManager.default.createDirectory(at: backup, withIntermediateDirectories: true)
            write("x", backup.appendingPathComponent("inside"))
            try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: backup.appendingPathComponent("inside").path)
        }
        var threw = false
        do { try BackupSwap.swap(in: backup, dataDir: dir) } catch { threw = true }
        expect(threw, "a restore that fails \(what) says so")
        expect(read(dir.appendingPathComponent("library.db")) == "today"
               && read(dir.appendingPathComponent("library.db-wal")) == "today-wal",
               "\(block ? "regression: " : "")and puts back everything it moved")
    }
}
