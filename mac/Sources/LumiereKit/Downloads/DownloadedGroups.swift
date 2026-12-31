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
        /// The show's own id: two shows can have one name.
        public let id: String
        public let name: String
        public let episodes: [LibraryEntry]

        /// "4 episodes, 2 unwatched"
        public var line: String {
            let unwatched = episodes.filter { !$0.isPlayed }.count
            let many = DownloadBatch.episodes(episodes.count)
            return unwatched == 0 ? "\(many), watched" : unwatched == episodes.count ? many : "\(many), \(unwatched) unwatched"
        }
    }

    /// Queued, downloading or failed — everything that cannot play yet.
    public let pending: [Pending]
    public let films: [LibraryEntry]
    public let shows: [Show]
    /// Bytes of finished downloads on disk.
    public let bytesOnDisk: Int64

    /// What can be played, with the size of its file.
    public let saved: [(entry: LibraryEntry, bytes: Int64)]
    /// What is under way, the one watched last first, then the next episode of each show begun here.
    public let goingOn: [LibraryEntry]
    /// The downloads whose files are gone. Counted and never named: some may be another room's.
    public let missing: [String]

    public init(records: [DownloadRecord], entries: [LibraryEntry], missing gone: Set<String> = []) {
        let byId = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let ordered = DownloadedOrder.ordered(records)
        pending = ordered.filter { $0.state != .complete }
            .compactMap { record in byId[record.itemId].map { Pending(entry: $0, record: record) } }
        missing = ordered.map(\.itemId).filter(gone.contains)
        let done = ordered.filter { $0.state == .complete && !gone.contains($0.itemId) }
        bytesOnDisk = done.reduce(0) { $0 + ($1.totalBytes ?? $1.receivedBytes) }
        saved = done.compactMap { record in byId[record.itemId].map { ($0, record.totalBytes ?? record.receivedBytes) } }
        let finished = saved.map(\.entry)
        films = finished.filter { $0.item.itemType != .episode }
        // Episodes under their show, shows by name, episodes in watching order.
        let episodes = Dictionary(grouping: finished.filter { $0.item.itemType == .episode }) {
            $0.item.seriesId ?? $0.item.seriesName ?? ""
        }
        shows = episodes.map { id, held in
            Show(id: id, name: held.first?.item.seriesName ?? "Episodes", episodes: held.sorted {
                ($0.item.parentIndexNumber ?? 0, $0.item.indexNumber ?? 0)
                    < ($1.item.parentIndexNumber ?? 0, $1.item.indexNumber ?? 0)
            })
        }
        .sorted {
            let order = $0.name.localizedStandardCompare($1.name)
            return order == .orderedSame ? $0.id < $1.id : order == .orderedAscending
        }
        let last: (LibraryEntry) -> Date = { $0.userData?.lastPlayedDate ?? .distantPast }
        let under = finished.filter { $0.userData?.isInProgress == true && !$0.isPlayed }.sorted { last($0) > last($1) }
        let busy = Set(under.compactMap(\.item.seriesId))
        goingOn = under + shows.filter { !busy.contains($0.id) }.compactMap { show in
            show.episodes.lastIndex(where: \.isPlayed).flatMap { show.episodes.dropFirst($0 + 1).first { !$0.isPlayed } }
        }
    }

    public var isEmpty: Bool { pending.isEmpty && films.isEmpty && shows.isEmpty && missing.isEmpty }

    /// "9 hr 20 to watch · 14.2 GB"
    public var about: String {
        let entries = saved.map(\.entry)
        let left = entries.allSatisfy(\.isPlayed) ? "All watched"
            : MetadataLine.runtimeText(Double(entries.minutesLeft) * 60).map { "\($0) to watch" } ?? "Less than a minute to watch"
        return [left,
                ByteCountFormatter.string(fromByteCount: bytesOnDisk, countStyle: .file)].joined(separator: " · ")
    }
}
