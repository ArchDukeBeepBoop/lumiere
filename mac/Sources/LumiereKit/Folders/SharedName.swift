import Foundation

/// The part that every file name in a folder has in common. Said once above them, so that each tile has room for what
/// tells it apart. Cut only between words, and not at all where a name would be left empty or like another.
public struct SharedName: Sendable, Equatable {
    public private(set) var start: String
    public private(set) var end: String
    public static let none = SharedName(start: "", end: "")

    /// Fewer letters than this are not worth a cut.
    static let least = 8

    private init(start: String, end: String) { (self.start, self.end) = (start, end) }

    public init(_ names: [String]) {
        self = .none
        guard names.count > 1, let first = names.first else { return }
        var start = Self.start(names.dropFirst().reduce(first) { $0.commonPrefix(with: $1) }, of: names)
        if start.count < Self.least { start = "" }
        let rest = names.map { String($0.dropFirst(start.count)) }
        var end = Self.end(rest)
        if end.count < Self.least { end = "" }
        let cut = SharedName(start: start, end: end)
        let left = names.map(cut.short)
        guard !cut.isEmpty, Set(left).count == Set(names).count, left.allSatisfy({ $0.contains { $0.isLetter || $0.isNumber } }) else { return }
        self = cut
    }

    public var isEmpty: Bool { start.isEmpty && end.isEmpty }

    /// What the cut part says, for the line above the files.
    public var words: String {
        [start, end].map { $0.trimmingCharacters(in: Self.gaps) }.filter { !$0.isEmpty }.joined(separator: " … ")
    }

    public func short(_ name: String) -> String {
        // Bytes: counting letters walks the whole name, several times over.
        let bytes = name.utf8
        guard !isEmpty, bytes.count > start.utf8.count + end.utf8.count, name.hasPrefix(start), name.hasSuffix(end),
              bytes.starts(with: start.utf8), bytes.suffix(end.utf8.count).elementsEqual(end.utf8) else { return name }
        let from = bytes.index(bytes.startIndex, offsetBy: start.utf8.count), to = bytes.index(bytes.endIndex, offsetBy: -end.utf8.count)
        return name[from..<to].trimmingCharacters(in: Self.gaps)
    }

    private static let gaps = CharacterSet(charactersIn: " _.-–—,")
    private static func isGap(_ letter: Character) -> Bool { letter.unicodeScalars.allSatisfy(gaps.contains) }

    /// Back to the end of a word; and one word further where only a number would be left: "Part 3", not "3".
    private static func start(_ common: String, of names: [String]) -> String {
        var kept = Substring(common)
        let isWhole = names.allSatisfy { $0.count == kept.count || $0.dropFirst(kept.count).first.map(isGap) == true }
        if !isWhole { while let last = kept.last, !isGap(last) { kept.removeLast() } }
        guard names.contains(where: { $0.dropFirst(kept.count).first { !isGap($0) }?.isNumber == true }) else { return String(kept) }
        let words = kept.reversed().drop(while: { $0 == " " })
        guard words.first?.isLetter == true else { return String(kept) }
        return String(String(words.drop { !isGap($0) }.reversed()))
    }

    private static func end(_ names: [String]) -> String {
        guard let first = names.first else { return "" }
        let turned = names.dropFirst().reduce(String(first.reversed())) { $0.commonPrefix(with: String($1.reversed())) }
        var kept = Substring(String(turned.reversed()))
        while let letter = kept.first, !isGap(letter), letter != "[", letter != "(" { kept.removeFirst() }
        return String(kept)
    }
}
