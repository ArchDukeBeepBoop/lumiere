import ControlCore
import Darwin
import Foundation
import LumiereKit

/// Keeps the menu's picture of the library current.
///
/// Read when the menu opens and on a slow beat while it stays open, never
/// otherwise: each reading goes through the server's whole library, and it was
/// done every 15 seconds all day. Off the main thread.
@MainActor
@Observable
final class LibraryMonitor {
    /// What the menu needs of it: sharing and the backup check. Its figures are in
    /// Settings › Upkeep › About This Library.
    private(set) var stats: ControlCore.LibraryStats?
    /// This Mac's address on the home network, for the Sharing row.
    private(set) var lanAddress: String?
    /// What the server is doing, and until when its own work waits.
    private(set) var now: ServerNow?
    private(set) var pausedUntil: Date?
    private(set) var shelf: [MenuShelf.Title] = []
    /// The disk the library is on.
    let disks = DiskWatch()

    static let database = BackupRestorer.dataDir.appendingPathComponent("library.db")
    static let logFile = BackupRestorer.dataDir.appendingPathComponent("logs/lumiered.log")

    /// Whether the menu is open.
    private(set) var isShown = false

    func menu(isOpen: Bool) {
        guard isOpen != isShown else { return }
        isShown = isOpen
        if isOpen {
            readNow()
            Task { await refresh() }
        }
    }

    /// Two small files on this Mac's own disk.
    func readNow() {
        if DemoFixtures.isEnabled { return showDemo() }
        let fresh = ServerFiles.now(), until = ServerFiles.pausedUntil()
        if fresh != now { now = fresh }
        if until != pausedUntil { pausedUntil = until }
    }

    func pause(until: Date?) {
        do { try ServerFiles.pause(until: until) } catch {
            Diagnostics.log("[server] the pause could not be written: \(error.localizedDescription)")
        }
        readNow()
    }

    private func readShelf() async {
        // The room is open, or nobody wants titles here: none are kept either.
        guard Preference.menuShowsContinue.value, !RoomChrome.isOpen else { return shelf = [] }
        let server = Self.database, finished = LibraryEntry.resumeCutoff
        let hidden = Set((UserDefaults.standard.string(forKey: AppModel.privateLibrariesKey) ?? "")
            .split(separator: ",").map(String.init))
        let fresh = await Task.detached(priority: .utility) { () -> [MenuShelf.Title]? in
            guard let client = try? LibraryDatabase.defaultURL() else { return nil }
            return MenuShelf.read(server: server, client: client, alsoPrivate: hidden, finishedAt: finished)
        }.value
        // It may have opened while they were read.
        guard !RoomChrome.isOpen else { return shelf = [] }
        if let fresh, fresh != shelf { shelf = fresh }
    }

    func refresh() async {
        if DemoFixtures.isEnabled { return showDemo() }
        await readShelf()
        let url = Self.database
        let fresh = await Task.detached(priority: .utility) {
            ControlCore.LibraryStats.read(database: url, counts: false)
        }.value
        // Assigned only when it changed, so an open menu is not redrawn every
        // beat for numbers that did not move.
        if fresh != stats { stats = fresh }
        await disks.look()
        let address = Self.homeAddress()
        if address != lanAddress { lanAddress = address }
    }

    /// The demo library's menu names nothing of the real one.
    private func showDemo() {
        var demo = ControlCore.LibraryStats()
        demo.listensOnNetwork = true
        if disks.disks.isEmpty { disks.showDemo() }
        (stats, lanAddress) = (demo, "192.168.60.20")
        now = ServerNow(watching: [.init(device: "Living Room TV", since: Date().addingTimeInterval(-2400))],
                        working: ["Checking that videos are whole"])
        shelf = [
            .init(id: "ep-1", name: "Harbour Lights", detail: "S1 E4 · The Tide Turns", progress: 0.42, minutesLeft: 26),
            .init(id: "movie-1", name: "The Long Quiet", detail: nil, progress: 0.71, minutesLeft: 34),
            .init(id: "ep-2", name: "Marble Hall", detail: "S2 E9 · Candlelight", progress: 0.13, minutesLeft: 41),
        ]
    }

    /// The first IPv4 address on Wi-Fi or Ethernet.
    ///
    /// Read from the interfaces, never by connecting anywhere: no packet leaves
    /// the machine, so macOS has no Local Network prompt to show. VPN tunnels
    /// (utun) are skipped on purpose — the server shares on the home network
    /// only, and an address on a tunnel is not where a television would look.
    static func homeAddress() -> String? {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else { return nil }
        defer { freeifaddrs(head) }

        var found: [String: String] = [:]
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = ptr.pointee
            guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET) else { continue }
            let name = String(cString: ifa.ifa_name)
            guard name.hasPrefix("en") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count),
                              nil, 0, NI_NUMERICHOST) == 0 else { continue }
            found[name] = String(decoding: host.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) },
                                 as: UTF8.self)
        }
        // en0 first: on a Mac that is the built-in port, Wi-Fi or Ethernet.
        return found["en0"] ?? found.keys.sorted().first.flatMap { found[$0] }
    }
}
