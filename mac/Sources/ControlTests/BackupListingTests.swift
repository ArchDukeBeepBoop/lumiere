import ControlCore
import Foundation

// regression: opening the menu to quit froze the app while the backup disk woke (2026-12-25).
func backupListingTests() {
    print("backup folders")
    let here = folder(), second = folder(), data = folder()
    write("a", here.appendingPathComponent("library-1.db")); write("a", second.appendingPathComponent("library-1.db"))
    write("b", second.appendingPathComponent("library-0.db")); write("c", data.appendingPathComponent("library.db.pre-x"))
    let both = BackupListing.read(backupDir: here, mirrorPath: second.path, dataDir: data)
    expect(both.backups.count == 2 && both.backups.filter(\.onMirror).map(\.url.lastPathComponent) == ["library-0.db"],
           "a copy in both folders is listed once, from the first")
    expect(both.mirror?.attached == true && both.mirror?.newest != nil && both.old.count == 1, "the second folder and old copies are read with it")
    let away = BackupListing.read(backupDir: here, mirrorPath: "/Volumes/not-here/Backups", dataDir: data)
    expect(away.mirror?.attached == false && away.backups.count == 1, "a disk that is away is said to be away")
    let control = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("Lumiere/Control")
    for name in ["BackupRows", "BackupBrowser", "BackupRestorer", "ServerSettingsView", "PictureFolder", "ServerProcess", "ServerProcess+Agent"] {
        let text = (try? String(contentsOf: control.appendingPathComponent(name + ".swift"), encoding: .utf8)) ?? ""
        for waits in ["contentsOfDirectory", "OldCopies.list", "resourceValues", "fileURLWithPath: mirror", "fileURLWithPath: folder"] {
            expect(!text.isEmpty && !text.contains(waits), "\(name) does not wait on a disk: \(waits)")
        }
    }
    let restorer = (try? String(contentsOf: control.appendingPathComponent("BackupRestorer.swift"), encoding: .utf8)) ?? ""
    expect(restorer.contains("Task.detached(priority: .userInitiated) {\n                BackupListing.read("), "the folders are read off the main thread")
}
