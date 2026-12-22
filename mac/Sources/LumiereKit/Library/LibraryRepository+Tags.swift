import Foundation

public extension LibraryRepository {
    /// The films and shows holding a tag, for the tag page (2026-12-21).
    ///
    /// Tags live on the server — thousands of TMDB keywords the cache never
    /// stores — so the server answers which titles hold one (`Items?Tags=`,
    /// level 19) and the rows come from the cache, through `visible`, so the
    /// room's rule holds here as everywhere. A failed request throws: a tag page
    /// that cannot reach the server says so, it never says "nothing shares it".
    func entriesTagged(_ tag: String, limit: Int = 500) async throws -> [LibraryEntry] {
        let response = try await client.items(
            types: [.movie, .series], recursive: true,
            sortBy: ["PremiereDate", "SortName"], sortOrder: .descending,
            limit: limit, tags: [tag], fields: .list
        )
        let ids = response.items.map(\.id)
        return await visible(try await entriesById(ids))
    }

    /// The tags worth showing on a title: the server's, trimmed and de-duplicated
    /// ignoring case, at most `limit`. Pure, for the detail page.
    nonisolated static func displayTags(_ tags: [String], limit: Int = 16) -> [String] {
        var seen = Set<String>()
        var out: [String] = []
        for raw in tags {
            let tag = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !tag.isEmpty, seen.insert(tag.lowercased()).inserted else { continue }
            out.append(tag)
            if out.count == limit { break }
        }
        return out
    }
}
