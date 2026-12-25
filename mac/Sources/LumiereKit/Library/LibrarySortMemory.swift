import Foundation

/// The order each library was last put in, so a wall you keep by what is
/// trending opens that way. Each room keeps its own, by library id.
public enum LibrarySortMemory {
    public static let storageKey = "librarySorts"

    public static func read(_ libraryId: String, from defaults: UserDefaults = .standard)
        -> (sort: LibraryRepository.Sort, descending: Bool?) {
        let parts = ((defaults.dictionary(forKey: storageKey) as? [String: String])?[libraryId] ?? "")
            .split(separator: ".").map(String.init)
        guard let raw = parts.first, let sort = LibraryRepository.Sort(rawValue: raw), sort != .latestContent
        else { return (.title, nil) }
        let descending: Bool? = parts.count == 2 ? parts[1] == "desc" : nil
        return (sort, descending)
    }

    public static func write(_ libraryId: String, sort: LibraryRepository.Sort, descending: Bool?,
                             to defaults: UserDefaults = .standard) {
        var all = defaults.dictionary(forKey: storageKey) as? [String: String] ?? [:]
        let direction = descending.map { $0 ? ".desc" : ".asc" } ?? ""
        all[libraryId] = sort == .title && descending == nil ? nil : sort.rawValue + direction
        defaults.set(all, forKey: storageKey)
    }
}
