import Foundation

/// Where the reader was: how far down each page was scrolled, how much of it
/// was loaded, and the folder open in each library.
///
/// Leaving the folder view — to the player, a detail page, another section —
/// put it back at the top of the library, so a file twenty folders and three
/// screens down had to be found again every time. Kept in memory only, for
/// this run of the app: a path names folders, and the private room's must not
/// reach the disk.
public struct FolderPlaceMemory: Sendable {
    public struct Step: Sendable, Equatable {
        public let id: String
        public let name: String
        public init(id: String, name: String) { self.id = id; self.name = name }
    }

    private var paths: [String: [Step]] = [:]
    private var offsets: [String: Double] = [:]
    /// Enough folders for a long session; the oldest are let go past it.
    public static let limit = 400
    private var order: [String] = []

    public init() {}

    public func path(library: String) -> [Step] { paths[library] ?? [] }

    public mutating func remember(path: [Step], library: String) {
        paths[library] = path.isEmpty ? nil : path
    }

    /// Per folder and per layout: an offset in the list is not one in the wall.
    public static func key(library: String, folder: String, layout: String) -> String {
        library + "\u{1}" + folder + "\u{1}" + layout
    }

    public func offset(_ key: String) -> Double? { offsets[key] }

    public mutating func remember(offset: Double, for key: String) {
        if offsets.updateValue(max(0, offset), forKey: key) == nil { order.append(key) }
        if order.count > Self.limit {
            let oldest = order.removeFirst()
            offsets[oldest] = nil
            counts[oldest] = nil
        }
    }

    /// How many rows a paged list had, so it is read back as long as it was.
    private var counts: [String: Int] = [:]
    public static let countLimit = 3000

    public func count(_ key: String) -> Int { min(counts[key] ?? 0, Self.countLimit) }

    public mutating func remember(count: Int, for key: String) { counts[key] = count }

    /// For a list put in a new order: its old place means nothing.
    public mutating func forget(_ key: String) {
        offsets[key] = nil
        counts[key] = nil
        order.removeAll { $0 == key }
    }
}
