import Foundation
import GRDB

/// What is inside a folder, at any depth: how much, how new, and a few of its videos to show.
public struct FolderContents: Sendable, Equatable {
    public private(set) var videos = 0
    /// Folders directly inside it that hold a video.
    public private(set) var folders = 0
    public private(set) var seconds = 0.0
    public private(set) var watched = 0
    public private(set) var newest: Date?
    /// At most `most`, in the order of their names, taken from the whole of the folder.
    public fileprivate(set) var prints: [LibraryEntry] = []

    /// Their ids, before they are read whole.
    public fileprivate(set) var chosen: [String] = []

    public static let most = 5

    /// As much of a video as adding up needs. A whole row has 60 columns, and there are thousands.
    public struct Video: Sendable {
        let id: String, path: String, seconds: Double, added: Date?, isPlayed: Bool, hasPicture: Bool

        public init(id: String, path: String, seconds: Double, added: Date?, isPlayed: Bool, hasPicture: Bool) {
            (self.id, self.path, self.seconds, self.added, self.isPlayed, self.hasPicture) = (id, path, seconds, added, isPlayed, hasPicture)
        }
    }

    public init() {}

    /// For a folder's own page, from its listing. The page asks at every redraw: nothing is sorted.
    public init(folders: [LibraryEntry], files: [LibraryEntry], inside: [String: FolderContents]) {
        self.folders = folders.count
        for file in files { add(seconds: file.item.runtimeSeconds, added: file.item.dateCreated, isPlayed: file.isPlayed) }
        for held in folders.compactMap({ inside[$0.id] }) {
            videos += held.videos
            seconds += held.seconds
            watched += held.watched
            newest = [newest, held.newest].compactMap { $0 }.max()
        }
        let still = files.first { $0.item.primaryTag != nil } ?? folders.lazy.compactMap { inside[$0.id]?.prints.first }.first
        prints = still.map { [$0] } ?? []
    }

    /// Gives every file to each folder above it. Pure.
    public static func read(_ folders: [LibraryEntry], files: [Video]) -> [String: FolderContents] {
        var ids: [String: String] = [:]
        for folder in folders { ids[path(of: folder)] = folder.id }
        var found: [String: FolderContents] = [:], shown: [String: [Video]] = [:], steps: [String: Set<String>] = [:]
        // Worked out once for each directory: a season's episodes are all under the same folders.
        var known: [Substring: [String]] = [:]
        for file in files {
            guard let end = file.path.lastIndex(of: "/") else { continue }
            let directory = file.path[..<end]
            let above = known[directory] ?? {
                var holding: [String] = [], at = directory, below: Substring?
                while !at.isEmpty {
                    if let id = ids[String(at)] {
                        holding.append(id)
                        if let below { steps[id, default: []].insert(String(below)) }
                    }
                    guard let slash = at.lastIndex(of: "/") else { break }
                    below = at[at.index(after: slash)...]
                    at = at[..<slash]
                }
                known[directory] = holding
                return holding
            }()
            for id in above {
                found[id, default: .init()].add(seconds: file.seconds, added: file.added, isPlayed: file.isPlayed)
                if file.hasPicture { shown[id, default: []].append(file) }
            }
        }
        for id in found.keys {
            found[id]?.folders = steps[id]?.count ?? 0
            found[id]?.chosen = spread(shown[id] ?? [])
        }
        return found
    }

    /// Evenly through the folder: the first five of a long one are often five of the same.
    private static func spread(_ files: [Video]) -> [String] {
        let picked = files.count > most ? (0..<most).map { files[$0 * files.count / most] } : files
        return picked.sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }.map(\.id)
    }

    private mutating func add(seconds more: Double?, added: Date?, isPlayed: Bool) {
        videos += 1
        seconds += max(0, more ?? 0)
        if isPlayed { watched += 1 }
        if let added, added > newest ?? .distantPast { newest = added }
    }

    /// The folder all of them are in, so that only what is under it is read.
    static func base(of folders: [LibraryEntry]) -> String {
        let paths = folders.map { path(of: $0).split(separator: "/", omittingEmptySubsequences: false).dropLast() }
        guard var shared = paths.first else { return "" }
        for path in paths.dropFirst() {
            let same = zip(shared, path).prefix { $0.0 == $0.1 }.count
            shared = shared.prefix(same)
        }
        return shared.joined(separator: "/")
    }

    /// A folder the server has no record of has its path for an id.
    static func path(of folder: LibraryEntry) -> String {
        let path = folder.item.path ?? folder.id
        return path.hasSuffix("/") ? String(path.dropLast()) : path
    }

    /// "12 videos, 4 h 10 min", "3 folders, 40 videos, 12 h".
    public var summary: String {
        var parts: [String] = []
        if folders > 0 { parts.append(folders == 1 ? "1 folder" : "\(folders) folders") }
        parts.append(videos == 1 ? "1 video" : "\(videos.formatted()) videos")
        if let length = Self.length(seconds) { parts.append(length) }
        return parts.joined(separator: ", ")
    }

    /// "23 min", "4 h 10 min", and past ten hours, whole hours.
    public static func length(_ seconds: Double) -> String? {
        let minutes = Int((seconds / 60).rounded())
        guard minutes > 0 else { return nil }
        if minutes < 60 { return "\(minutes) min" }
        if minutes >= 600 { return "\(Int((Double(minutes) / 60).rounded()).formatted()) h" }
        return minutes % 60 == 0 ? "\(minutes / 60) h" : "\(minutes / 60) h \(minutes % 60) min"
    }
}

public extension LibraryRepository {
    /// What each of these folders holds. Outside the actor: every page would wait with it.
    nonisolated func folderContents(libraryId: String, of folders: [LibraryEntry]) async throws -> [String: FolderContents] {
        guard !folders.isEmpty else { return [:] }
        let base = FolderContents.base(of: folders)
        return try await database.writer.read { db in
            // "+" keeps SQLite on the index of paths. A range, not LIKE: these paths are full of brackets.
            let rows = try Row.fetchCursor(db, sql: """
                SELECT item.id, item.path, item.runTimeTicks, item.dateCreated, item.primaryTag IS NOT NULL, IFNULL(userData.played, 0)
                FROM item LEFT JOIN userData ON userData.itemId = item.id
                WHERE item.path >= ? AND item.path < ? AND +item.libraryId = ? AND NOT item.isFolder AND item.extraType IS NULL
                ORDER BY item.path
                """, arguments: [base + "/", base + "0", libraryId])
            var files: [FolderContents.Video] = []
            while let row = try rows.next() {
                let ticks: Int64 = row[2] ?? 0
                let added: Date? = row[3]
                files.append(FolderContents.Video(id: row[0], path: row[1], seconds: Double(ticks) / 10_000_000,
                                                  added: added, isPlayed: row[5], hasPicture: row[4]))
            }
            var found = FolderContents.read(folders, files: files)
            let wanted = Set(found.values.flatMap(\.chosen))
            let whole = try LibraryEntry.fetchAll(db, ItemRecord.filter(keys: wanted).including(optional: ItemRecord.userDataAssociation))
            let byId = Dictionary(whole.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            for (id, held) in found {
                let prints: [LibraryEntry] = held.chosen.compactMap { byId[$0] }
                found[id]?.prints = prints
            }
            return found
        }
    }
}
