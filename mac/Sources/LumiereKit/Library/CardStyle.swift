import Foundation

public extension Preference {
    /// The card picked for a library, "id=style,…". One not listed takes the
    /// card its kind calls for. See `CardStyle`.
    static let cardStyles = StringKey("cardStyles", default: "")
}

/// What a title is drawn as on Home: an object from the world it comes from.
public enum CardStyle: String, Sendable, CaseIterable {
    /// A cinema ticket, a manga volume, an animation cel, a video tape, a
    /// wargame's unit card, a box set of films.
    case ticket, volume, cel, tape, unit, box
    /// Plain posters, for a library whose owner prefers them.
    case poster

    public var name: String {
        switch self {
        case .ticket: "Cinema Ticket"
        case .volume: "Manga Volume"
        case .cel: "Animation Cel"
        case .tape: "Video Tape"
        case .unit: "Unit Card"
        case .box: "Box Set"
        case .poster: "Posters"
        }
    }

    /// What Settings offers. A box set is for collections, which are always one.
    public static let choices: [CardStyle] = [.ticket, .volume, .cel, .tape, .unit, .poster]

    /// A show's card differs from a film's, and anime's from both.
    public static func usual(isShow: Bool, isAnime: Bool) -> CardStyle {
        isShow ? (isAnime ? .volume : .tape) : (isAnime ? .cel : .ticket)
    }

    public static func style(for item: ItemRecord, isAnime: Bool, stored: String) -> CardStyle {
        switch item.itemType {
        case .boxSet: return .box
        case .series, .season, .episode:
            return picked(item.libraryId, in: stored) ?? usual(isShow: true, isAnime: isAnime)
        default:
            return picked(item.libraryId, in: stored) ?? usual(isShow: false, isAnime: isAnime)
        }
    }

    public static func picked(_ libraryId: String?, in stored: String) -> CardStyle? {
        libraryId.flatMap { choices(from: stored)[$0] }
    }

    static func choices(from stored: String) -> [String: CardStyle] {
        stored.split(separator: ",").reduce(into: [:]) { out, pair in
            let parts = pair.split(separator: "=", maxSplits: 1).map(String.init)
            if parts.count == 2, let style = CardStyle(rawValue: parts[1]) { out[parts[0]] = style }
        }
    }

    /// `stored` with one library changed; nil puts it back to its kind's own.
    public static func storing(_ style: CardStyle?, for libraryId: String, in stored: String) -> String {
        var all = choices(from: stored)
        all[libraryId] = style
        return all.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value.rawValue)" }.joined(separator: ",")
    }
}

/// A title down a book's spine, one character under another.
public enum SpineTitle {
    public static let most = 9

    /// Nil unless the title is written in Japanese: anything else is turned on its side.
    /// An English name after the Japanese one is left off.
    public static func characters(_ title: String?) -> [String]? {
        guard let title, isJapanese(title) else { return nil }
        var words = title.split(whereSeparator: \.isWhitespace)
        while let last = words.last, !isJapanese(last) { words.removeLast() }
        let all = words.joined().map(upright)
        return all.count > most ? all.prefix(most - 1) + ["︙"] : all
    }

    private static func isJapanese(_ text: some StringProtocol) -> Bool {
        text.unicodeScalars.contains { (0x3040...0x30FF).contains($0.value) || (0x4E00...0x9FFF).contains($0.value) }
    }

    /// Marks that lie along the line are turned with it.
    private static func upright(_ c: Character) -> String {
        switch c {
        case "ー", "-", "–", "—": "｜"
        case "…": "︙"
        case "〜", "～", "~": "≀"
        default: String(c)
        }
    }
}
