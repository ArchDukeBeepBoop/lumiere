import Foundation
import GRDB

/// The whole of a franchise, in the order it was released.
///
/// A show and its films are separate rows in separate libraries — *Ghost in the
/// Shell* is a series in Anime, four films in Anime Movies and an OVA line, and
/// nothing in the app says they are one thing. So the release order lives in the
/// viewer's head, and the part you have not seen is a search away rather than a
/// glance away.
///
/// Read from the collections that already exist rather than from a new grouping
/// pass: a BoxSet is exactly this statement, the app can already propose them
/// from `FranchiseGrouping`, and inventing a second answer would let the two
/// disagree about what belongs together.
public extension LibraryRepository {

    struct FranchisePart: Sendable, Identifiable {
        public let entry: LibraryEntry
        /// Whether this is the title being looked at.
        public let isCurrent: Bool
        public var id: String { entry.id }
    }

    struct Franchise: Sendable {
        public let name: String
        public let collectionId: String
        public let parts: [FranchisePart]
    }

    /// The franchise an item belongs to, if any.
    ///
    /// Ordered by release, not by name or by the order the collection was built
    /// in: a franchise is a sequence, and the only question its page answers is
    /// what comes next. Items with no date sort last rather than as year zero,
    /// which would put an unscraped OVA before the film that started everything.
    func franchise(for itemId: String) async throws -> Franchise? {
        let privacy = privacyFilter() ?? "1"
        let memberships: [ItemRecord] = try await database.writer.read { [serverId] db in
            try ItemRecord
                .filter(Column("serverId") == serverId)
                .filter(Column("type") == JellyfinItem.ItemType.boxSet.rawValue)
                .filter(sql: HiddenCollections.filterSQL)
                .filter(sql: privacy)
                .fetchAll(db)
        }

        // Asked of the server: the cache records a show's library as its parent,
        // never its collection, so walking it found no show's franchise at all.
        // Theme collections come back excluded. No answer is no strip, never a
        // guess from the cache.
        let holding = try await client.collectionsContaining(itemId)
        if holding.contains(where: { id in !memberships.contains { $0.id == id } }) {
            Diagnostics.log("[franchise] \(itemId): \(holding.count) collections, some not in the cache")
        }
        let byId = Dictionary(memberships.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        for collection in holding.compactMap({ byId[$0] }) {
            let members = try await collectionMembers(collectionId: collection.id)
            // A pair is not a franchise. Two titles in a collection is a
            // double bill, and a strip saying so under one of them is noise.
            guard members.count >= 3 else {
                Diagnostics.log("[franchise] \(collection.id): \(members.count) members, not a franchise")
                continue
            }

            let ordered = members.sorted {
                let left = FranchiseOrdering.date($0) ?? .distantFuture, right = FranchiseOrdering.date($1) ?? .distantFuture
                return left == right ? $0.item.sortName < $1.item.sortName : left < right
            }
            return Franchise(
                name: collection.name,
                collectionId: collection.id,
                parts: ordered.map {
                    FranchisePart(entry: $0, isCurrent: $0.id == itemId)
                }
            )
        }
        return nil
    }

    /// The shows and films in a collection, of this room. From the server: no sync records
    /// what a collection holds, and asking the cache found nothing for any of them.
    private func collectionMembers(collectionId: String) async throws -> [LibraryEntry] {
        try await collectionItems(collectionId: collectionId)
            .filter { $0.item.itemType == .series || $0.item.itemType == .movie }
    }
}
