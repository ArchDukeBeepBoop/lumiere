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
    public func setScope(privateIds: Set<String>, roomIds: Set<String>, isKnown: Bool = true) {
        privateLibraryIds = privateIds
        roomLibraryIds = roomIds
        privateListIsUnknown = !isKnown
    }

    /// Whether the room is open, for the requests the server answers for one room.
    var inRoom: Bool { !roomLibraryIds.isEmpty }

    /// What stays out of sight with the room closed: the private libraries, and the
    /// files opened from their folders. See `PrivateFiles`.
    var hiddenLibraryIds: Set<String> {
        privateLibraryIds.isEmpty ? [] : privateLibraryIds.union([LocalLibrary.privateOpenedLibraryId])
    }

    /// Whether a row is in one of these libraries, itself or through its show or the film
    /// it is an extra of: one cached outside a sync carries no library of its own. Never NULL, which
    /// `libraryId NOT IN (…)` is for such a row, and a NULL rule drops the row: marking
    /// one library private would have emptied half the app.
    static func inLibraries(_ ids: Set<String>) -> String {
        let list = sqlList(ids)
        return "(COALESCE(item.libraryId, '') IN (\(list)) OR (item.libraryId IS NULL AND EXISTS "
            + "(SELECT 1 FROM item s WHERE s.id IN (item.seriesId, item.parentId) AND s.libraryId IN (\(list)))))"
    }

    func privacyFilter() -> String? {
        if !roomLibraryIds.isEmpty {
            let list = Self.sqlList(roomLibraryIds)
            // Episodes cached outside a sync carry no libraryId; their show does.
            return "(item.libraryId IN (\(list)) OR item.seriesId IN "
                + "(SELECT s.id FROM item s WHERE s.libraryId IN (\(list))) OR (item.libraryId IS NULL "
                + "AND item.parentId IN (SELECT s.id FROM item s WHERE s.libraryId IN (\(list)))))"
        }
        if privateListIsUnknown { return "0" }
        return hiddenLibraryIds.isEmpty ? nil : "NOT \(Self.inLibraries(hiddenLibraryIds))"
    }

    /// Drops anything in a private library, for lists the server produced: Next
    /// Up, server search, filmographies. Those come back as ids, so
    /// `privacyFilter()` never sees them, and four such lists leaked before this.
    /// Every new one goes through here.
    ///
    /// Episodes are checked through their series too, and extras through their film: one
    /// cached outside a sync has no `libraryId` of its own.
    public func visible(_ entries: [LibraryEntry]) async -> [LibraryEntry] {
        if !roomLibraryIds.isEmpty { return await onlyInRoom(entries) }
        if privateListIsUnknown { return [] }
        guard !privateLibraryIds.isEmpty, !entries.isEmpty else { return entries }
        let hidden = hiddenLibraryIds
        let hiddenOwners = await owners(of: entries, inLibraries: hidden)
        return entries.filter { entry in
            if let library = entry.item.libraryId, hidden.contains(library) { return false }
            let its = Self.owners(entry)
            guard !its.isEmpty else { return true }
            // Owners that could not be read: only what names its own library may pass.
            guard let hiddenOwners else { return entry.item.libraryId != nil }
            return hiddenOwners.isDisjoint(with: its)
        }
    }

    /// In the room: keep only what belongs to its libraries, directly or
    /// through its show.
    private func onlyInRoom(_ entries: [LibraryEntry]) async -> [LibraryEntry] {
        let room = roomLibraryIds
        let roomOwners = await owners(of: entries, inLibraries: room)
        return entries.filter { entry in
            if let library = entry.item.libraryId, room.contains(library) { return true }
            return roomOwners.map { !$0.isDisjoint(with: Self.owners(entry)) } ?? false
        }
    }

    /// Quoted for an `IN (…)` list, quotes doubled.
    static func sqlList(_ ids: Set<String>) -> String {
        ids.map { "'" + $0.replacingOccurrences(of: "'", with: "''") + "'" }.joined(separator: ",")
    }

    /// What a row belongs to: its show, and where it names no library, its parent.
    private static func owners(_ entry: LibraryEntry) -> [String] {
        [entry.item.seriesId, entry.item.libraryId == nil ? entry.item.parentId : nil].compactMap { $0 }
    }

    /// The owners of these entries that live in one of `libraries`.
    /// One read, shared by both directions of the rule: outside the room it
    /// names what to drop, inside what to keep. Nil where the cache could not be
    /// read, which is not the same as none.
    private func owners(of entries: [LibraryEntry], inLibraries libraries: Set<String>) async -> Set<String>? {
        let ids = Set(entries.flatMap(Self.owners))
        guard !ids.isEmpty else { return [] }
        return try? await database.writer.read { db -> Set<String> in
            let placeholders = ids.map { _ in "?" }.joined(separator: ",")
            let rows = try Row.fetchAll(db, sql: "SELECT id, libraryId FROM item WHERE id IN (\(placeholders))",
                                        arguments: StatementArguments(Array(ids)))
            return Set(rows.compactMap { row -> String? in
                guard let library: String = row["libraryId"], libraries.contains(library),
                      let id: String = row["id"] else { return nil }
                return id
            })
        }
    }
}
