import Foundation
import GRDB

/// What the server knows of each title beyond its row: how it is doing out in
/// the world, its tags, and the languages in its files. `GET /Lumiere/Facts`.
public struct TitleFacts: Decodable, Sendable {
    public struct Title: Decodable, Sendable {
        var f: String?, s: String?, l: String?, q: String?
        var h: Bool?
        var a: [String]?, u: [String]?
        var t: [Int]?
        var tr: Int?, mo: Int?, ye: Int?, al: Int?, be: Int?
    }
    let tags: [String]
    let items: [String: Title]
}

public extension JellyfinClient {
    /// Every title's facts, or nil where `tag` is still the newest version.
    func titleFacts(since tag: String?) async throws -> (facts: TitleFacts, tag: String)? {
        guard let answer = try await sendUnlessSame(path: "Lumiere/Facts", tag: tag) else { return nil }
        return (try JSONDecoder().decode(TitleFacts.self, from: answer.data), answer.tag)
    }
}

public extension LibraryRepository {
    /// Brings the filter bar's data up to date. True when it changed. A failed
    /// request throws and leaves what is there.
    @discardableResult
    func refreshFacts() async throws -> Bool {
        let held = try await database.writer.read { try String.fetchOne($0, sql: "SELECT tag FROM factVersion") }
        guard let (facts, tag) = try await client.titleFacts(since: held) else { return false }
        try await saveFacts(facts, tag: tag)
        return true
    }

    /// Whether anything is known of how titles are doing.
    func hasStandings() async throws -> Bool {
        try await database.writer.read { try Bool.fetchOne($0, sql: "SELECT EXISTS (SELECT 1 FROM standing WHERE overall > 0)") ?? false }
    }

    func saveFacts(_ facts: TitleFacts, tag: String) async throws {
        try await database.writer.write { db in
            try db.execute(sql: "DELETE FROM fact; DELETE FROM standing; DELETE FROM factVersion")
            let fact = try db.makeStatement(sql: "INSERT OR IGNORE INTO fact (itemId, kind, value) VALUES (?, ?, ?)")
            let standing = try db.makeStatement(sql: """
                INSERT INTO standing (itemId, trending, month, year, overall, best) VALUES (?, ?, ?, ?, ?, ?)
                """)
            for (id, title) in facts.items {
                func add(_ field: TitleFilter.Field, _ values: [String?]?) throws {
                    for case let value? in values ?? [] where !value.isEmpty {
                        try fact.execute(arguments: [id, field.rawValue, value])
                    }
                }
                try add(.format, [title.f])
                try add(.status, [title.s])
                try add(.language, [title.l])
                try add(.quality, [title.q, title.h == true ? "HDR" : nil])
                try add(.audio, title.a)
                try add(.subtitles, title.u)
                try add(.tag, title.t?.map { facts.tags.indices.contains($0) ? facts.tags[$0] : nil })
                if title.tr != nil || title.mo != nil || title.ye != nil || title.al != nil || title.be != nil {
                    try standing.execute(arguments: [id, title.tr, title.mo, title.ye, title.al, title.be])
                }
            }
            try db.execute(sql: "INSERT INTO factVersion (tag) VALUES (?)", arguments: [tag])
        }
    }

    /// What each filter can be set to in one library, the most held first, so
    /// the bar never offers a choice with nothing behind it. Years and seasons
    /// are in their own order.
    func filterChoices(libraryId: String, types: [JellyfinItem.ItemType]) async throws
        -> [TitleFilter.Field: [GenreTally]] {
        async let genres = genreTallies(types: types, libraryId: libraryId)
        async let studios = studioTallies(types: types, libraryId: libraryId)
        async let countries = countryTallies(types: types, libraryId: libraryId)
        let names = types.map { "'\($0.rawValue)'" }.joined(separator: ",")
        let scope = "item.libraryId = ? AND item.extraType IS NULL AND item.type IN (\(names)) AND \(HiddenCollections.filterSQL)"
        var out: [TitleFilter.Field: [GenreTally]] = try await database.writer.read { db in
            var found: [TitleFilter.Field: [GenreTally]] = [:]
            let rows = try Row.fetchAll(db, sql: """
                SELECT f.kind AS kind, f.value AS value, COUNT(*) AS n FROM item CROSS JOIN fact f ON f.itemId = item.id
                WHERE \(scope) GROUP BY f.kind, f.value ORDER BY n DESC, f.value COLLATE NOCASE
                """, arguments: [libraryId])
            for row in rows {
                guard let field = TitleFilter.Field(rawValue: row["kind"]) else { continue }
                found[field, default: []].append(GenreTally(name: row["value"], count: row["n"]))
            }
            for (field, sql, order) in [(TitleFilter.Field.year, TitleFilter.yearSQL, "DESC"),
                                        (.season, TitleFilter.quarterSQL, "ASC")] {
                found[field] = try Row.fetchAll(db, sql: """
                    SELECT \(sql) AS value, COUNT(*) AS n FROM item WHERE \(scope) AND (\(sql)) > 0
                    GROUP BY 1 ORDER BY 1 \(order)
                    """, arguments: [libraryId]).map { GenreTally(name: String($0["value"] as Int), count: $0["n"]) }
            }
            return found
        }
        out[.genre] = try await genres
        out[.studio] = try await studios
        out[.country] = try await countries
        return out
    }
}
