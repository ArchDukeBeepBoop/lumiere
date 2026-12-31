import Foundation
import GRDB

// MARK: - Hidden shelf items

public extension LibraryRepository {
    /// Removes an item from Continue Watching and Next Up.
    ///
    /// Local only. Jellyfin has no equivalent, and the tempting shortcut — marking it
    /// watched so it falls out of the server's Next Up — would corrupt real watch
    /// history on every other client.
    func hideFromShelves(itemId: String) async throws {
        try await database.writer.write { db in
            try db.execute(
                sql: "INSERT OR REPLACE INTO hiddenShelfItem (itemId, hiddenAt) VALUES (?, ?)",
                arguments: [itemId, Date()]
            )
        }
        LibraryChangeFeed.shared.note("hidden from shelves", itemId: itemId)
    }

    func unhideFromShelves(itemId: String) async throws {
        try await database.writer.write { db in
            try db.execute(sql: "DELETE FROM hiddenShelfItem WHERE itemId = ?", arguments: [itemId])
        }
        LibraryChangeFeed.shared.note("unhidden", itemId: itemId)
    }

    /// Empties the hidden list in one go.
    ///
    /// Only this local list is dropped — no item, file or watch state is touched,
    /// exactly as with unhiding one at a time. Worth having as its own call rather
    /// than looping the single-item version, because a list built up over months is
    /// otherwise a click per row to clear.
    func clearHiddenShelfItems() async throws {
        try await database.writer.write { db in
            try db.execute(sql: "DELETE FROM hiddenShelfItem")
        }
        LibraryChangeFeed.shared.note("hidden list cleared")
    }

    /// Forgets that an item was ever watched, here and on the server, and
    /// unhides it: there is nothing left to hide. The file and its star stay.
    /// False when the server refused, and then nothing has changed.
    @discardableResult
    func clearWatchHistory(itemId: String) async -> Bool {
        guard await clearWatchState(itemId: itemId) else { return false }
        try? await unhideFromShelves(itemId: itemId)
        return true
    }

    /// Clears the history of everything currently on the hidden list, then empties
    /// the list itself.
    ///
    /// The two together are what "remove this from my history" actually means:
    /// unhiding alone would put every one of them straight back on the shelves it
    /// was hidden from, which is the opposite of the intent.
    func clearWatchHistoryForHiddenItems() async throws {
        var ids = try await hiddenShelfIds()
        // The other room's stay: they were not in the list this was pressed under.
        let entries = try await shelfEntries(ids)
        ids.subtract(Set(entries.map(\.id)).subtracting(await visible(entries).map(\.id)))
        // One the server refused stays hidden, or it would be back on the shelf.
        for id in ids { await clearWatchHistory(itemId: id) }
    }

    func hiddenShelfIds() async throws -> Set<String> {
        try await database.writer.read { db in
            Set(try String.fetchAll(db, sql: "SELECT itemId FROM hiddenShelfItem"))
        }
    }

    func hiddenShelfEntries() async throws -> [LibraryEntry] {
        await visible(try await shelfEntries(hiddenShelfIds()))
    }

    private func shelfEntries(_ ids: Set<String>) async throws -> [LibraryEntry] {
        guard !ids.isEmpty else { return [] }
        return try await database.writer.read { db in
            let request = ItemRecord
                .filter(ids.contains(Column("id")))
                .including(optional: ItemRecord.userDataAssociation)
                .order(Column("sortName"))
            return try LibraryEntry.fetchAll(db, request)
        }
    }
}
