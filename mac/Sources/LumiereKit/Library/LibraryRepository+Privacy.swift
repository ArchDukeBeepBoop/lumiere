import Foundation
import GRDB

/// Libraries that stay out of sight unless you go looking for them.
///
/// Split from LibraryRepository.swift for the project's 300-line rule.
/// A media library is not a neutral list. Plenty of collections hold something
/// their owner would rather not have appear behind a shoulder — on the home
/// screen, in Continue Watching, in a search for an unrelated word, or in the
/// spotlight at the top of the app. Marking a library private takes it out of
/// every one of those *without* taking it away: browsing straight into it still
/// works, and everything in it is untouched.
///
/// Stated plainly, because the alternative implies more than is true: this is not
/// a security boundary. There is no password on it, the files are where they
/// always were, and anything with access to this machine can read them. It stops
/// accidents, which is what almost everyone actually wants.
extension LibraryRepository {

    public func setPrivateLibraryIds(_ ids: Set<String>) {
        privateLibraryIds = ids
    }

    /// Enters the private room (the private libraries' ids) or leaves it
    /// (empty). Inside, every cross-library read is limited to those
    /// libraries — the room's Home, search and Continue Watching are its own,
    /// and nothing from the rest of the library is mixed in.
    public func setRoomLibraryIds(_ ids: Set<String>) {
        roomLibraryIds = ids
    }

    /// Both at once, which is how a room switch must set them. Set one after the
    /// other, there was a moment — after "hide nothing" and before "only the
    /// room" — when every query answered for both rooms. See `RoomScope`.
    public func setScope(privateIds: Set<String>, roomIds: Set<String>) {
        privateLibraryIds = privateIds
        roomLibraryIds = roomIds
    }

    /// SQL that survives NULL. `libraryId NOT IN (…)` is NULL for a row with no
    /// library — collection members, search results, anything cached outside a
    /// sync — and a NULL predicate filters the row out, which would have made
    /// marking one library private empty half the app.
    func privacyFilter() -> String? {
        if !roomLibraryIds.isEmpty {
            let list = Self.sqlList(roomLibraryIds)
            // Episodes cached outside a sync carry no libraryId; their show does.
            return "(item.libraryId IN (\(list)) OR item.seriesId IN "
                + "(SELECT s.id FROM item s WHERE s.libraryId IN (\(list))))"
        }
        guard !privateLibraryIds.isEmpty else { return nil }
        let list = Self.sqlList(privateLibraryIds)
        return "(item.libraryId IS NULL OR item.libraryId NOT IN (\(list)))"
    }

    /// Drops anything in a private library, for lists the server produced: Next
    /// Up, server search, filmographies. Those come back as ids, so
    /// `privacyFilter()` never sees them, and four such lists leaked before this.
    /// Every new one goes through here.
    ///
    /// Episodes are checked through their series too: one cached outside a sync has
    /// no `libraryId` of its own.
    public func visible(_ entries: [LibraryEntry]) async -> [LibraryEntry] {
        if !roomLibraryIds.isEmpty { return await onlyInRoom(entries) }
        guard !privateLibraryIds.isEmpty, !entries.isEmpty else { return entries }
        let hidden = privateLibraryIds

        let hiddenSeries = await series(of: entries, inLibraries: hidden)

        return entries.filter { entry in
            if let library = entry.item.libraryId, hidden.contains(library) { return false }
            if let series = entry.item.seriesId, hiddenSeries.contains(series) { return false }
            return true
        }
    }

    /// In the room: keep only what belongs to its libraries, directly or
    /// through its show.
    private func onlyInRoom(_ entries: [LibraryEntry]) async -> [LibraryEntry] {
        let room = roomLibraryIds
        let inRoomSeries = await series(of: entries, inLibraries: room)
        return entries.filter { entry in
            if let library = entry.item.libraryId, room.contains(library) { return true }
            if let series = entry.item.seriesId, inRoomSeries.contains(series) { return true }
            return false
        }
    }

    /// Quoted for an `IN (…)` list, quotes doubled.
    static func sqlList(_ ids: Set<String>) -> String {
        ids.map { "'" + $0.replacingOccurrences(of: "'", with: "''") + "'" }.joined(separator: ",")
    }

    /// The shows among these entries' series that live in one of `libraries`.
    /// One read, shared by both directions of the rule: outside the room it
    /// names what to drop, inside what to keep. An unreadable cache names none:
    /// in the room that keeps nothing extra; outside, an episode cached with no
    /// library of its own would pass, the one way this rule fails open.
    private func series(of entries: [LibraryEntry], inLibraries libraries: Set<String>) async -> Set<String> {
        let seriesIds = Set(entries.compactMap(\.item.seriesId))
        guard !seriesIds.isEmpty else { return [] }
        return (try? await database.writer.read { db -> Set<String> in
            let placeholders = seriesIds.map { _ in "?" }.joined(separator: ",")
            let rows = try Row.fetchAll(db, sql: "SELECT id, libraryId FROM item WHERE id IN (\(placeholders))",
                                        arguments: StatementArguments(Array(seriesIds)))
            return Set(rows.compactMap { row -> String? in
                guard let library: String = row["libraryId"], libraries.contains(library),
                      let id: String = row["id"] else { return nil }
                return id
            })
        }) ?? []
    }
}
