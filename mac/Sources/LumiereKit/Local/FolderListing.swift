import Foundation

/// One line in the On This Computer browser: a folder, a file or a stream.
public struct BrowseItem: Identifiable, Hashable, Sendable {
    public var id: URL { url }
    public let url: URL
    public let name: String
    public let isFolder: Bool
    /// Zero for a folder, whose size would take reading everything inside.
    public let size: Int64
    /// When it was changed, or opened for a Recent row.
    public var date: Date
    /// Seconds and picture height, known once the file has been looked at.
    public var length: Double = 0
    public var height = 0
    public var isMissing = false

    public init(url: URL, name: String, isFolder: Bool, size: Int64 = 0, date: Date = .distantPast) {
        self.url = url
        self.name = name
        self.isFolder = isFolder
        self.size = size
        self.date = date
    }
}

/// Reading folders the way a player wants them read: folders and what can be
/// played, nothing else, in Finder's order.
public enum FolderListing {
    private static let keys: Set<URLResourceKey> =
        [.isDirectoryKey, .isPackageKey, .fileSizeKey, .contentModificationDateKey]

    /// What is in a folder. Throws where it cannot be read, so "no permission"
    /// and "the drive is gone" never look like an empty folder.
    public static func list(_ folder: URL) throws -> [BrowseItem] {
        try FileManager.default.contentsOfDirectory(
            at: folder, includingPropertiesForKeys: Array(keys), options: [.skipsHiddenFiles]
        ).compactMap(item)
    }

    /// One file or folder, nil for what a player has no use for.
    public static func item(_ url: URL) -> BrowseItem? {
        guard let values = try? url.resourceValues(forKeys: keys) else { return nil }
        let isFolder = values.isDirectory == true && values.isPackage != true
        guard isFolder || LocalLibrary.isPlayable(url) || StreamPlaylist.isPlaylist(url) else { return nil }
        return BrowseItem(url: url, name: url.lastPathComponent, isFolder: isFolder,
                          size: isFolder ? 0 : Int64(values.fileSize ?? 0),
                          date: values.contentModificationDate ?? .distantPast)
    }

    /// Every file and folder under one whose name holds all the words typed,
    /// however deep. Stops at `limit`, and when the search is given up.
    public static func search(_ words: String, under folder: URL, limit: Int = 500) -> [BrowseItem] {
        let wanted = terms(words)
        guard !wanted.isEmpty, let walk = FileManager.default.enumerator(
            at: folder, includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles, .skipsPackageDescendants]) else { return [] }
        var found: [BrowseItem] = []
        while let url = walk.nextObject() as? URL {
            if Task.isCancelled || found.count >= limit { break }
            if matches(url.lastPathComponent, wanted), let hit = item(url) { found.append(hit) }
        }
        return found
    }

    /// "show 03" finds `Show.S01E03.mkv`: dots and underscores are spaces, and
    /// the words may come in any order.
    static func terms(_ words: String) -> [String] {
        plain(words).split(separator: " ").map(String.init)
    }

    static func matches(_ name: String, _ terms: [String]) -> Bool {
        let name = plain(name)
        return terms.allSatisfy { name.contains($0) }
    }

    private static func plain(_ text: String) -> String {
        text.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil)
            .map { "._-".contains($0) ? " " : String($0) }.joined()
    }

    /// Folders first whichever way the files are ordered.
    public static func foldersFirst(_ items: [BrowseItem]) -> [BrowseItem] {
        items.filter(\.isFolder) + items.filter { !$0.isFolder }
    }

    public enum Offer: Equatable, Sendable {
        case resume(URL)
        case next(URL)
    }

    /// What to play in this folder: the file left part-way, or the one after
    /// the last watched. Nil in a folder nothing has been watched in.
    public static func offer(in items: [BrowseItem], places: [URL: FilePlace]) -> Offer? {
        let files = items.filter { !$0.isFolder }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        if let started = files.last(where: { places[$0.url]?.isStarted == true }) { return .resume(started.url) }
        guard let last = files.lastIndex(where: { places[$0.url]?.isWatched == true }) else { return nil }
        return files.dropFirst(last + 1).first.map { .next($0.url) }
    }
}
