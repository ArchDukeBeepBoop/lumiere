import ControlCore
import Foundation
import LumiereKit

/// How the library's disk is doing, for the menu, and each time its connection drops, for the
/// log. Read once a minute from macOS's own records, off the main thread; the disk is left alone.
@MainActor
@Observable
final class DiskWatch {
    private(set) var disks: [MediaDisk] = []
    /// What the menu draws, written for news only.
    private(set) var logs: [String: DropLog] = kept()
    /// With the time of the last look.
    @ObservationIgnored private lazy var latest = logs

    private static let key = "mediaDiskDropsCounted"

    private static func kept() -> [String: DropLog] {
        // Until 29 December 2026 it was filled with drops that never happened.
        UserDefaults.standard.removeObject(forKey: "mediaDiskDrops")
        return UserDefaults.standard.data(forKey: key)
            .flatMap { try? JSONDecoder().decode([String: DropLog].self, from: $0) } ?? [:]
    }

    /// The demo library's menu names no real disk.
    func showDemo(isMissing: Bool = false) {
        disks = [MediaDisk(name: "Films", state: isMissing ? .missing : .asleep)]
    }

    func look() async {
        guard !DemoFixtures.isEnabled else { return }
        let database = LibraryMonitor.database
        let (fresh, start) = await Task.detached(priority: .utility) {
            (LibraryStats.volumes(database: database).map(MediaDisk.look), MediaDisk.startOfMac())
        }.value
        // A database that did not answer says nothing of the disks.
        guard let fresh else { return }
        if fresh != disks { disks = fresh }
        var isNews = false
        for disk in fresh {
            guard let count = disk.drops else { continue }
            let now = Date(), isAsleep = disk.state == .asleep
            if let new = latest[disk.name]?.see(count: count, macStarted: start, isAsleep: isAsleep, at: now) {
                guard new > 0 else { continue }
                Diagnostics.log("[disk] the media disk dropped its connection and came back"
                    + (latest[disk.name]?.lastWasAsleep == true ? ", while asleep" : "") + ", \(count) since the Mac started")
            } else {
                latest[disk.name] = DropLog(count: count, macStarted: start, isAsleep: isAsleep, now: now)
            }
            isNews = true
        }
        guard isNews else { return }
        logs = latest
        UserDefaults.standard.set(try? JSONEncoder().encode(latest), forKey: Self.key)
    }
}
