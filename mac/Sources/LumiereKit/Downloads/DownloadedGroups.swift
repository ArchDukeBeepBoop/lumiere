import Foundation

/// Whether a download may go on, given the room left on the disk.
///
/// This Mac runs with tens of gigabytes free, and a 4K film is fifty of them:
/// a download that filled the disk would take the library cache, the logs and
/// every other app's writes down with it. A margin is kept back, and a
/// download that would eat into it stops before it begins.
public enum DownloadSpace {
    /// Kept free whatever is downloading.
    public static let reserveBytes: Int64 = 5_000_000_000

    public static func allows(freeBytes: Int64, remainingBytes: Int64, reserveBytes: Int64 = reserveBytes) -> Bool {
        freeBytes - remainingBytes >= reserveBytes
    }

    /// Free space on the volume holding `url`, or nil when the system will not say
    /// — and nil is "unknown", never "full": the download goes on.
    public static func freeBytes(at url: URL) -> Int64? {
        let values = try? url.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        return values?.volumeAvailableCapacityForImportantUsage
    }
}

/// The Downloaded page, arranged: what is still on its way, then films, then
/// shows with their episodes under them.
public struct DownloadedGroups: Sendable {
    public struct Pending: Sendable, Identifiable {
        public let entry: LibraryEntry
        public let record: DownloadRecord
        public var id: String { entry.id }
    }

    public struct Show: Sendable, Identifiable {
        public let name: String
        public let episodes: [LibraryEntry]
        public var id: String { name }
    }

    /// Queued, downloading or failed — everything that cannot play yet.
    public let pending: [Pending]
    public let films: [LibraryEntry]
    public let shows: [Show]
    /// Bytes of finished downloads on disk.
    public let bytesOnDisk: Int64

    public init(records: [DownloadRecord], entries: [LibraryEntry]) {
        let byId = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let ordered = DownloadedOrder.ordered(records)
        pending = ordered.filter { $0.state != .complete }
            .compactMap { record in byId[record.itemId].map { Pending(entry: $0, record: record) } }
        let done = ordered.filter { $0.state == .complete }
        bytesOnDisk = done.reduce(0) { $0 + ($1.totalBytes ?? $1.receivedBytes) }
        let finished = done.compactMap { byId[$0.itemId] }
        films = finished.filter { $0.item.itemType != .episode }
        // Episodes under their show, shows by name, episodes in watching order.
        let episodes = Dictionary(grouping: finished.filter { $0.item.itemType == .episode }) {
            $0.item.seriesName ?? "Episodes"
        }
        shows = episodes.keys.sorted { $0.localizedStandardCompare($1) == .orderedAscending }.map { name in
            Show(name: name, episodes: episodes[name, default: []].sorted {
                ($0.item.parentIndexNumber ?? 0, $0.item.indexNumber ?? 0)
                    < ($1.item.parentIndexNumber ?? 0, $1.item.indexNumber ?? 0)
            })
        }
    }

    public var isEmpty: Bool { pending.isEmpty && films.isEmpty && shows.isEmpty }
}
