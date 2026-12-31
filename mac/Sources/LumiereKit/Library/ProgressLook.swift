import Foundation

public extension Preference {
    /// How Home tells Continue Watching from Up Next. See `ProgressLook`.
    static let progressLook = StringKey("progressLook", default: ProgressLook.film.rawValue)
}

/// The two rows of things you are part-way through, drawn so neither is taken for
/// the other: what you stopped in the middle of, and what you have not opened yet.
public enum ProgressLook: String, Sendable, CaseIterable {
    /// A strip of film; an upright poster with a paper band.
    case film
    /// A ticket torn where you stopped; a whole one.
    case ticket
    /// One large picture; a printed list.
    case programme
    /// A still; a clapperboard.
    case slate
    /// The same still in both rows, as they were.
    case plain

    public var name: String {
        switch self {
        case .film: "Film Frame and Poster"
        case .ticket: "Torn and Whole Tickets"
        case .programme: "Big Screen and Programme"
        case .slate: "Still and Clapperboard"
        case .plain: "Same Stills in Both"
        }
    }

    /// The private room keeps its own look, and never takes this one.
    public static func inUse(stored: String, inRoom: Bool) -> ProgressLook {
        inRoom ? .plain : ProgressLook(rawValue: stored) ?? .film
    }

    /// Where a ticket is torn: how far in you are, held where both halves still read.
    public static func tear(at progress: Double?) -> Double {
        min(0.72, max(0.4, progress ?? 0.4))
    }

    /// The boxes on a clapperboard. One it has no figure for is left out, never "0".
    public static func slate(for item: ItemRecord) -> [Box] {
        var boxes: [Box] = []
        if let season = item.parentIndexNumber, season > 0 { boxes.append(Box(label: "Season", figure: season)) }
        if let episode = item.indexNumber { boxes.append(Box(label: "Episode", figure: episode)) }
        if boxes.isEmpty, let year = item.productionYear { boxes.append(Box(label: "Year", figure: year)) }
        if let seconds = item.runtimeSeconds, seconds >= 30 {
            boxes.append(Box(label: "Minutes", figure: Int((seconds / 60).rounded())))
        }
        return boxes
    }

    public struct Box: Sendable, Equatable {
        public let label: String
        public let figure: Int
        public init(label: String, figure: Int) { self.label = label; self.figure = figure }
    }
}
