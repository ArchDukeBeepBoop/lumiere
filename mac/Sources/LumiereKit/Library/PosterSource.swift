import Foundation
import GRDB

/// Where a poster came from, as a cover's menu says it.
///
/// Added 2026-11-25 to tell covers apart by site: AniList's are the
/// official release art.
public enum PosterSource {
    /// The two sites a title can be matched on, and so can take its poster from.
    public enum Site: String, CaseIterable, Sendable {
        case tmdb = "TMDB"
        case aniList = "AniList"
    }

    /// "Poster from AniList"; nil when the server did not say.
    public static func label(_ source: String?) -> String? {
        guard let source, !source.isEmpty else { return nil }
        return source == "Identify" ? "Poster chosen in Identify" : "Poster from \(source)"
    }
}

public extension LibraryRepository {
    /// Writes the server's answer into the cache in one transaction. Rows the
    /// answer leaves out keep what they had: a missing entry is not a removal.
    func fillPosterSources(_ sources: [String: String]) async throws {
        try await database.writer.write { db in
            let update = try db.makeStatement(sql: "UPDATE item SET posterSource = ? WHERE id = ?")
            for (id, source) in sources {
                try update.execute(arguments: [source, id])
            }
        }
    }
}
