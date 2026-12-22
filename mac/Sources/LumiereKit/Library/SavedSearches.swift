import Foundation

/// Search results kept on purpose.
///
/// A search lived only as long as the search page: leave it and the titles it
/// had turned up were gone, and finding them again meant remembering what had
/// been typed. A saved search keeps the titles themselves — the ids, in the
/// order they were shown — not the words, so a result the server found by cast
/// or synopsis is still there next time even if the cache could not find it.
///
/// Each room keeps its own (`RoomPreferences.keys`): a search saved in the
/// private room names what is in it, and must not be listed outside. Entries
/// are still read through `LibraryRepository.visible` when shown.
public struct SavedSearch: Codable, Equatable, Identifiable, Sendable {
    public var id: UUID
    public var term: String
    public var itemIds: [String]
    public var savedAt: Date

    public init(id: UUID = UUID(), term: String, itemIds: [String], savedAt: Date = Date()) {
        self.id = id
        self.term = term
        self.itemIds = itemIds
        self.savedAt = savedAt
    }
}

public enum SavedSearches {
    public static let key = "savedSearches"
    /// Plenty for "things I will forget", few enough that the list stays a list.
    public static let limit = 60

    public static func all(_ defaults: UserDefaults = .standard) -> [SavedSearch] {
        guard let data = defaults.data(forKey: key) else { return [] }
        // An unreadable list is not an empty one: say so, and leave the stored
        // bytes alone so the next save cannot overwrite them with nothing.
        guard let list = try? JSONDecoder().decode([SavedSearch].self, from: data) else {
            Diagnostics.log("[search] saved searches unreadable; left as they are")
            return []
        }
        return list
    }

    /// Saves `itemIds` under `term`, newest first. Saving the same words again
    /// replaces that save rather than adding a twin — it is the same search,
    /// with whatever it finds now. Returns the save, or nil when there was
    /// nothing to keep or the stored list could not be read.
    @discardableResult
    public static func save(term: String, itemIds: [String], now: Date = Date(),
                            _ defaults: UserDefaults = .standard) -> SavedSearch? {
        let words = term.trimmingCharacters(in: .whitespacesAndNewlines)
        var seen = Set<String>()
        let ids = itemIds.filter { seen.insert($0).inserted }
        guard !words.isEmpty, !ids.isEmpty, isWritable(defaults) else { return nil }
        var list = all(defaults)
        let previous = list.first { $0.term.caseInsensitiveCompare(words) == .orderedSame }
        list.removeAll { $0.term.caseInsensitiveCompare(words) == .orderedSame }
        let saved = SavedSearch(id: previous?.id ?? UUID(), term: words, itemIds: ids, savedAt: now)
        list.insert(saved, at: 0)
        write(Array(list.prefix(limit)), defaults)
        return saved
    }

    /// What Save keeps: the selected results when some are selected, in the
    /// order shown, otherwise every result.
    public static func idsToKeep(results: [String], selected: Set<String>) -> [String] {
        let picked = results.filter { selected.contains($0) }
        return picked.isEmpty ? results : picked
    }

    public static func remove(id: UUID, _ defaults: UserDefaults = .standard) {
        guard isWritable(defaults) else { return }
        write(all(defaults).filter { $0.id != id }, defaults)
    }

    /// The save under these words, if there is one.
    public static func saved(term: String, _ defaults: UserDefaults = .standard) -> SavedSearch? {
        let words = term.trimmingCharacters(in: .whitespacesAndNewlines)
        return all(defaults).first { $0.term.caseInsensitiveCompare(words) == .orderedSame }
    }

    /// False when something is stored and cannot be read: writing then would
    /// replace every saved search with the one being added.
    private static func isWritable(_ defaults: UserDefaults) -> Bool {
        guard let data = defaults.data(forKey: key) else { return true }
        return (try? JSONDecoder().decode([SavedSearch].self, from: data)) != nil
    }

    private static func write(_ list: [SavedSearch], _ defaults: UserDefaults) {
        guard let data = try? JSONEncoder().encode(list) else { return }
        defaults.set(data, forKey: key)
    }
}

public extension LibraryRepository {
    /// A saved search's titles, in the order they were saved, through the
    /// privacy rule. Titles since removed from the library are simply absent;
    /// a failed read throws rather than answering with none.
    func savedSearchEntries(_ saved: SavedSearch) async throws -> [LibraryEntry] {
        await visible(try await entriesById(saved.itemIds))
    }
}
