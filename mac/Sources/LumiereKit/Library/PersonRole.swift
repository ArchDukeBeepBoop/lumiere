import Foundation

/// The sections of a person's page: what they did, each kind its own.
///
/// "Appears in" is everything they are seen in — films and shows they star in
/// and the short appearances: a guest role in one episode, which the server now
/// keeps from TMDB's episode credits. Then the work behind the camera, where
/// there is any. A director's page used to be one wall of everything, with no
/// way to tell what they directed from what they turned up in.
public enum PersonRole: String, CaseIterable, Identifiable, Sendable {
    case appearsIn, directed, written, produced

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .appearsIn: return "Appears in"
        case .directed: return "Directed"
        case .written: return "Written"
        case .produced: return "Produced"
        }
    }

    /// The server's credit kinds this section shows. See LumiereServer's
    /// `PersonTypes` filter.
    public var personTypes: [String] {
        switch self {
        case .appearsIn: return ["Actor", "GuestStar"]
        case .directed: return ["Director"]
        case .written: return ["Writer"]
        case .produced: return ["Producer"]
        }
    }
}

/// One row of cast and crew on a detail page.
///
/// On a show's page the row is the show's people and the episode on screen's
/// own: the regular cast, that episode's guest stars, and that episode's
/// director and writers. It used to be one or the other — the episode's people
/// replaced the show's — and since episodes carried no credits, a show's page
/// listed its directors only at the far end of the show's own credits, thirtieth
/// or later, where nobody scrolled. Each person appears once for each kind of
/// credit.
///
/// By importance to the title (2026-11-29, the Director's order): the main cast
/// in billing order, then the side characters (guest stars), then the director,
/// the writers, and the rest of the crew. Within each kind the episode on
/// screen's own credit leads, so its guest stars and its director change with
/// the episode (the 2026-11-27 guarantee). An episode with no credits of its
/// own leaves the show's row whole.
public enum CastAndCrew {
    public static func row(show: [Person], episode: [Person]) -> [Person] {
        var seen = Set<String>()
        var ordered: [(rank: Int, index: Int, person: Person)] = []
        // By kind first, then the episode's credit ahead of the show's within
        // a kind, then billing order as the server sent it.
        for (block, people) in [(0, episode), (1, show)] {
            for person in people {
                let key = (person.id ?? person.name ?? "") + "|" + (person.type ?? "")
                guard !key.hasPrefix("|"), seen.insert(key).inserted else { continue }
                ordered.append((rank(of: person.type) * 10 + block, ordered.count, person))
            }
        }
        ordered.sort { $0.rank == $1.rank ? $0.index < $1.index : $0.rank < $1.rank }
        return ordered.map(\.person)
    }

    /// Faces first, then the people who made it, director leading the crew.
    /// Anything unrecognised sorts last rather than being dropped.
    static func rank(of type: String?) -> Int {
        switch type {
        case "Actor": return 0
        case "GuestStar": return 1
        case "Director": return 2
        case "Writer": return 3
        case "Producer": return 4
        default: return 5
        }
    }
}
