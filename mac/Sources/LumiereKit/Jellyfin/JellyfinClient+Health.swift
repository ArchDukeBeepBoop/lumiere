import Foundation

/// One kind of library damage, as the server counts it.
public struct LibraryHealthIssue: Decodable, Sendable, Identifiable, Equatable {
    public let kind: String
    public let count: Int
    public var samples: [Sample]
    /// How many are in the room that asked. `count` is the whole library's.
    public var here: Int? = nil
    /// The count at the server's last nightly snapshot, where it has one.
    public var since: Int? = nil
    /// No longer looked for, by choice.
    public var off: Bool? = nil

    /// The number to show: this room's.
    public var shown: Int { here ?? count }

    public var id: String { kind }

    /// "3 new since yesterday", "2 fewer since yesterday", or nil.
    public var changeSinceYesterday: String? {
        guard let since, since != shown else { return nil }
        let delta = shown - since
        return delta > 0 ? "\(delta) new since yesterday" : "\(-delta) fewer since yesterday"
    }

    public struct Sample: Decodable, Sendable, Identifiable, Equatable {
        public let id: String
        public let name: String
        public let path: String
        /// Pieces that can be dealt with one at a time — a show's seasons.
        public let parts: [Part]?
        /// The library (view) it belongs to, for keeping the room's titles in the
        /// room. Nil from a server older than the tag. See `scoped`.
        public let library: String?
        /// What is wrong with the file, as the server put it. See `trouble`.
        public let why: String?

        public init(id: String, name: String, path: String = "", parts: [Part]? = nil, library: String? = nil, why: String? = nil) {
            self.id = id; self.name = name; self.path = path; self.parts = parts; self.library = library; self.why = why
        }

        /// In the same words as on the title's own page.
        public var trouble: String? { IncompleteVideo.note(why) }

        enum CodingKeys: String, CodingKey {
            case id = "ID", name = "Name", path = "Path", parts = "Parts", library = "Library", why = "Why"
        }
    }

    public struct Part: Decodable, Sendable, Identifiable, Equatable {
        public let id: String
        public let name: String
        /// The file itself, where the choice is between copies. Nil for anything else.
        public let file: CopyDetails?
        public init(id: String, name: String, file: CopyDetails? = nil) { (self.id, self.name, self.file) = (id, name, file) }
        enum CodingKeys: String, CodingKey { case id = "ID", name = "Name", file = "File" }
    }

    enum CodingKeys: String, CodingKey {
        case kind = "Kind", count = "Count", samples = "Samples", since = "Since", here = "Here", off = "Off"
    }
}

public extension LibraryHealthIssue {
    /// The examples this room may show. Outside the private room, nothing from a
    /// private library; inside it, only the room's own. A sample whose library is
    /// not known stays out of the room and in the rest of the app — the same
    /// side `visible` puts an unknown on. Counts are left whole: a number names
    /// nothing. Found on 2026-12-14: Settings listed private titles' names
    /// outside the room.
    static func scoped(_ issues: [LibraryHealthIssue], privateIds: Set<String>, inRoom: Bool) -> [LibraryHealthIssue] {
        guard !privateIds.isEmpty else { return issues }
        return issues.map { issue in
            guard !ofTheWhole.contains(issue.kind) else { return issue }
            var kept = issue
            kept.samples = issue.samples.filter { sample in
                let isPrivate = sample.library.map(privateIds.contains) ?? false
                return inRoom ? isPrivate : !isPrivate
            }
            return kept
        }
    }

    /// About the library itself, not any title: told in both rooms.
    private static let ofTheWhole: Set<String> = ["LibraryShrank", "BackupUnusable", "PrivateNames"]

    /// The kinds that went up since `seen`. A count that fell is progress,
    /// not news; a kind never seen before counts from zero.
    static func grown(_ issues: [LibraryHealthIssue], since seen: [String: Int]) -> Set<String> {
        Set(issues.filter { $0.shown > (seen[$0.kind] ?? 0) }.map(\.kind))
    }
}

public extension JellyfinClient {
    /// What is wrong with the library, for one room: every kind with a few examples, or one
    /// kind with everything found. Lumiere's own server only; a Jellyfin server throws.
    func libraryHealth(kind: String? = nil, inRoom: Bool) async throws -> [LibraryHealthIssue] {
        struct Response: Decodable, Sendable { let Issues: [LibraryHealthIssue] }
        var query = [URLQueryItem(name: "Room", value: inRoom ? "private" : "main")]
        if let kind { query.append(URLQueryItem(name: "Kind", value: kind)) }
        return try await send(Response.self, path: "Library/Health", query: query).Issues
    }

    /// What is left alone in one room.
    func ignoredHealth(inRoom: Bool) async throws -> [IgnoredFinding] {
        struct Response: Decodable, Sendable { let Ignored: [IgnoredFinding] }
        return try await send(Response.self, path: "Library/Health/Ignored",
                              query: [URLQueryItem(name: "Room", value: inRoom ? "private" : "main")]).Ignored
    }

    /// Leaves findings alone from now on. See `IgnoredFinding.wholeKind`.
    func dismissHealth(kind: String, keys: [String]) async throws {
        try await sendVoid(path: "Library/Health/Dismiss",
                           body: try JSONSerialization.data(withJSONObject: ["Kind": kind, "Keys": keys]))
    }

    /// Brings ignored findings back, those named and no others.
    func restoreHealth(kind: String, keys: [String]) async throws {
        try await sendVoid(path: "Library/Health/Restore", method: "POST",
                           body: try JSONSerialization.data(withJSONObject: ["Kind": kind, "Keys": keys]))
    }

    /// Moves misfiled episodes into the folders of their seasons, all or none. `Move` is
    /// what undoing them asks for.
    func moveMisfiled(itemIds: [String]) async throws -> MovedEpisodes {
        try await send(MovedEpisodes.self, path: "Library/Health/MoveMisfiled", method: "POST",
                       body: try JSONSerialization.data(withJSONObject: ["Ids": itemIds]))
    }

    /// Moves files (with their sidecars) and folders into another folder of the
    /// same library, or to its top by the library's id; all or nothing. A folder without a row
    /// goes by its path. `undoMisfiledMove` puts the last move back. Server level 31.
    func moveItems(_ itemIds: [String], intoFolder folderId: String) async throws -> MovedItems {
        try await send(
            MovedItems.self, path: "Lumiere/Items/Move", method: "POST",
            body: try JSONSerialization.data(withJSONObject: ["Ids": itemIds, "Folder": folderId])
        )
    }

    /// Tells what was moved in Finder. The answer holds the moves the library followed.
    func followMoves(_ moves: [MovedItems.Move]) async throws -> MovedItems {
        try await send(
            MovedItems.self, path: "Lumiere/Items/Followed", method: "POST",
            body: try JSONSerialization.data(withJSONObject: ["Moves": moves.map { ["From": $0.From, "To": $0.To] }])
        )
    }

    /// Puts a move back: the last one, or the one given if nothing was moved since (410 if so).
    func undoMisfiledMove(_ move: Int? = nil) async throws {
        try await sendVoid(path: "Library/Health/UndoMove", method: "POST",
                           body: try move.map { try JSONSerialization.data(withJSONObject: ["Move": $0]) })
    }

    /// Takes a frame for every file with no picture, in the background.
    func takeMissingFrames() async throws {
        try await sendVoid(path: "Metadata/Frames", method: "POST")
    }
}

public struct MovedEpisodes: Decodable, Sendable {
    public let Episodes: Int
    public let Move: Int
}

/// A finding someone chose to leave alone.
public struct IgnoredFinding: Decodable, Sendable, Identifiable, Equatable {
    /// The key that stands for a whole kind, no longer looked for.
    public static let wholeKind = "*"

    public let kind: String
    public let key: String
    public let name: String
    public let library: String?

    public var id: String { kind + "/" + key }
    public var isWholeKind: Bool { key == Self.wholeKind }
    /// The kind it is listed under: a season is ignored as part of its show's gaps.
    public var healthKind: String { kind == "MissingEpisodesSeason" ? "MissingEpisodes" : kind }

    enum CodingKeys: String, CodingKey { case kind = "Kind", key = "Key", name = "Name", library = "Library" }
}
