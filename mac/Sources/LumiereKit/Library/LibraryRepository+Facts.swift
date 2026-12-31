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

    /// An answer's version as it goes back to the server: quotes and all, which
    /// `headerSafeValue` takes off, and without which it is never recognised.
    /// Nil for anything a header could not carry.
    static func headerSafeTag(_ tag: String) -> String? {
        !tag.isEmpty && tag.utf8.allSatisfy { (0x21...0x7E).contains($0) } ? tag : nil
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

    /// Writes the rows that differ. A day's new standings move a few hundred
    /// titles, and this used to write all 63,000 rows again for them.
    func saveFacts(_ facts: TitleFacts, tag: String) async throws {
        let (fact, standing) = Self.rows(of: facts)
        try await database.writer.write { db in
            let heldFacts = try Set(Row.fetchCursor(db, sql: "SELECT itemId, kind, value FROM fact")
                .map { FactRow(itemId: $0[0], kind: $0[1], value: $0[2]) })
            let drop = try db.makeStatement(sql: "DELETE FROM fact WHERE itemId = ? AND kind = ? AND value = ?")
            for row in heldFacts.subtracting(fact) { try drop.execute(arguments: [row.itemId, row.kind, row.value]) }
            let add = try db.makeStatement(sql: "INSERT INTO fact (itemId, kind, value) VALUES (?, ?, ?)")
            for row in fact.subtracting(heldFacts) { try add.execute(arguments: [row.itemId, row.kind, row.value]) }

            var heldStandings: [String: [Int?]] = [:]
            let held = try Row.fetchCursor(db, sql: "SELECT itemId, trending, month, year, overall, best FROM standing")
            while let row = try held.next() { heldStandings[row[0]] = (1...5).map { row[$0] } }
            for id in heldStandings.keys where standing[id] == nil {
                try db.execute(sql: "DELETE FROM standing WHERE itemId = ?", arguments: [id])
            }
            let place = try db.makeStatement(sql: """
                INSERT OR REPLACE INTO standing (itemId, trending, month, year, overall, best) VALUES (?, ?, ?, ?, ?, ?)
                """)
            for (id, places) in standing where heldStandings[id] != places {
                try place.execute(arguments: StatementArguments([id] + places as [(any DatabaseValueConvertible)?]))
            }
            try db.execute(sql: "DELETE FROM factVersion; INSERT INTO factVersion (tag) VALUES (?)", arguments: [tag])
        }
    }

    private struct FactRow: Hashable { let itemId, kind, value: String }

    /// The answer as the two tables hold it.
    private static func rows(of facts: TitleFacts) -> (facts: Set<FactRow>, standings: [String: [Int?]]) {
        var rows: Set<FactRow> = []
        var standings: [String: [Int?]] = [:]
        for (id, title) in facts.items {
            func add(_ field: TitleFilter.Field, _ values: [String?]?) {
                for case let value? in values ?? [] where !value.isEmpty {
                    rows.insert(FactRow(itemId: id, kind: field.rawValue, value: value))
                }
            }
            add(.format, [title.f])
            add(.status, [title.s])
            add(.language, [title.l])
            add(.quality, [title.q, title.h == true ? "HDR" : nil])
            add(.audio, title.a)
            add(.subtitles, title.u)
            add(.tag, title.t?.map { facts.tags.indices.contains($0) ? facts.tags[$0] : nil })
            let places = [title.tr, title.mo, title.ye, title.al, title.be]
            if places.contains(where: { $0 != nil }) { standings[id] = places }
        }
        return (rows, standings)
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
