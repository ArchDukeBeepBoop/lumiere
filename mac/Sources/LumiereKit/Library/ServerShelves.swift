import Foundation

/// A named row the server keeps inside a collection — one per author in
/// Anime by Women Creators (`GET /Lumiere/CollectionShelves/{id}`, level 17).
public struct ServerShelf: Decodable, Sendable, Equatable {
    public let name: String
    public let ids: [String]
    public init(name: String, ids: [String]) { self.name = name; self.ids = ids }
    enum CodingKeys: String, CodingKey { case name = "Name", ids = "Ids" }
}

/// What the server says about how a collection is laid out.
public struct CollectionLayout: Decodable, Sendable {
    public let Shelves: [ServerShelf]?
    public let Ranked: Bool?
}

/// The server's rows for one collection, read the way the page groups: a
/// member moved by hand still wins, then the server's row, then the app's own
/// grouping by kind. The server's rows come first, in its order.
public struct ServerShelves: Sendable {
    public let shelves: [ServerShelf]
    private let byItem: [String: String]
    private let order: [String: Int]

    public init(_ shelves: [ServerShelf] = []) {
        self.shelves = shelves
        var byItem: [String: String] = [:], order: [String: Int] = [:]
        for (index, shelf) in shelves.enumerated() {
            if order[shelf.name] == nil { order[shelf.name] = index }
            for id in shelf.ids where byItem[id] == nil { byItem[id] = shelf.name }
        }
        self.byItem = byItem
        self.order = order
    }

    public func label(for id: String) -> String? { byItem[id] }

    /// Ahead of every automatic row ("Series" ranks 0); nil for a row the
    /// server did not name.
    public func rank(_ title: String) -> Int? { order[title].map { $0 - 1_000 } }
}
