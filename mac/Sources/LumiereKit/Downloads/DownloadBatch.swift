import Foundation

/// Several titles that go together on a page: a show's episodes, or a film alone.
public struct DownloadBatch: Sendable, Identifiable, Equatable {
    public let id: String
    public let name: String
    public let entries: [LibraryEntry]
    public let bytes: Int64

    public var minutes: Int { entries.minutesLeft }

    /// "Season 2, episodes 3 to 7", "4 episodes", or a film's year.
    public var which: String {
        guard let first = entries.first else { return "" }
        guard first.item.itemType == .episode else { return first.item.productionYear.map(String.init) ?? "" }
        let numbers = entries.compactMap(\.item.indexNumber)
        let seasons = Set(entries.map(\.item.parentIndexNumber))
        let runs = numbers.count == entries.count && zip(numbers, numbers.dropFirst()).allSatisfy { $1 == $0 + 1 }
        guard runs, seasons.count == 1, let season = seasons.first ?? nil else { return Self.episodes(entries.count) }
        return entries.count == 1 ? "Season \(season), episode \(numbers[0])"
            : "Season \(season), episodes \(numbers[0]) to \(numbers[numbers.count - 1])"
    }

    public static func episodes(_ count: Int) -> String { count == 1 ? "1 episode" : "\(count) episodes" }

    /// `titles` put together by show, in the order each first comes.
    public static func of(_ titles: [(entry: LibraryEntry, bytes: Int64)]) -> [DownloadBatch] {
        var order: [String] = []
        var held: [String: [(entry: LibraryEntry, bytes: Int64)]] = [:]
        for title in titles {
            let item = title.entry.item
            let id = item.itemType == .episode ? item.seriesId ?? item.id : item.id
            if held[id] == nil { order.append(id) }
            held[id, default: []].append(title)
        }
        return order.compactMap { id in
            guard let these = held[id], let first = these.first?.entry.item else { return nil }
            return DownloadBatch(id: id, name: first.itemType == .episode ? first.seriesName ?? first.name : first.name,
                                 entries: these.map(\.entry), bytes: these.reduce(0) { $0 + $1.bytes })
        }
    }
}

public extension LibraryEntry {
    /// Nothing for one that was watched.
    var secondsLeft: Double {
        isPlayed ? 0 : max(0, (item.runtimeSeconds ?? 0) - (userData?.resumeSeconds ?? 0))
    }
}

public extension [LibraryEntry] {
    /// Added up first: a minute at a time, a shelf of short clips came to nothing at all.
    var minutesLeft: Int { Int(reduce(0) { $0 + $1.secondsLeft } / 60) }
}

/// What a trip may be filled from, by the name the server knows it by.
public enum TripSource: String, CaseIterable, Sendable, Identifiable {
    case watching, starred, new
    public var id: String { rawValue }
    public var title: String {
        switch self {
        case .watching: "What You're Watching"
        case .starred: "Favourites"
        case .new: "New Films"
        }
    }
}

/// What the server chose for a trip of so many `minutes`, of which `here` are on this Mac already.
public struct DownloadTrip: Sendable {
    public static let hours = [2, 4, 8, 12, 20]

    public let minutes: Int
    public let here: Int
    public private(set) var titles: [PackedTitle]
    /// The shows and films taken out again.
    public var left: Set<String> = []

    public init(minutes: Int, here: Int, titles: [PackedTitle] = []) {
        self.minutes = minutes
        self.here = here
        self.titles = titles
    }

    public var batches: [DownloadBatch] { DownloadBatch.of(titles.map { ($0.entry, $0.bytes) }) }
    public var going: [DownloadBatch] { batches.filter { !left.contains($0.id) } }
    public var bytes: Int64 { going.reduce(0) { $0 + $1.bytes } }
    public var packed: Int { going.reduce(0) { $0 + $1.minutes } }

    /// The minutes still empty, or 0 when only a few are.
    public var short: Int {
        let empty = minutes - here - packed
        return empty >= 20 ? empty : 0
    }

    public mutating func add(_ more: [PackedTitle]) {
        let had = Set(titles.map(\.entry.id))
        titles += more.filter { !had.contains($0.entry.id) }
    }
}

/// A title chosen for a trip, and the size of its file.
public struct PackedTitle: Sendable {
    public let entry: LibraryEntry
    public let bytes: Int64
    public init(entry: LibraryEntry, bytes: Int64) {
        self.entry = entry
        self.bytes = bytes
    }
}

/// What could go to make room: the watched first, then the rest, the largest first.
public struct DownloadClearing: Sendable {
    public let watched: [DownloadBatch]
    public let unwatched: [DownloadBatch]

    public init(saved: [(entry: LibraryEntry, bytes: Int64)]) {
        func batches(_ these: [(entry: LibraryEntry, bytes: Int64)]) -> [DownloadBatch] {
            DownloadBatch.of(these).sorted { $0.bytes > $1.bytes }
        }
        watched = batches(saved.filter { $0.entry.isPlayed })
        unwatched = batches(saved.filter { !$0.entry.isPlayed })
    }
}
