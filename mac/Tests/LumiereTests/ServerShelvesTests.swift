import Foundation
import LumiereKit
import TestKit

@MainActor
func registerServerShelvesTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("A collection's rows from the server") { t in
        // regression: Anime by Women Creators had no way to show a row per author (2026-12-16).
        t.test("regression: each member sits in the server's row, those rows first, in its order") {
            let rows = ServerShelves([ServerShelf(name: "Rumiko Takahashi", ids: ["a", "b"]),
                                      ServerShelf(name: "Hiromu Arakawa", ids: ["c"])])
            t.expectEqual(rows.label(for: "b"), "Rumiko Takahashi")
            t.expectEqual(rows.label(for: "c"), "Hiromu Arakawa")
            t.expectEqual(rows.label(for: "z"), nil)
            t.expect((rows.rank("Rumiko Takahashi") ?? 0) < (rows.rank("Hiromu Arakawa") ?? 0))
            t.expect((rows.rank("Hiromu Arakawa") ?? 0) < 0, "ahead of Series, which ranks 0")
            t.expectEqual(rows.rank("Series"), nil)
        }
        t.test("the page groups by a hand-made move, then the server's row, then by kind") {
            let page = source("Sources/Lumiere/Detail/DetailModel+Collections.swift")
            t.expect(page.contains("shelfLabelOverrides[entry.id] ?? serverShelves.label(for: entry.id)"))
            t.expect(page.contains("serverShelves.rank(left) ?? Self.shelfRank(left)"))
            // No answer keeps what is shown.
            t.expect(page.contains("if let layout = try? await repository.collectionLayout(collectionId: itemId)"))
            t.expect(ServerCompatibility.requiredLevel >= 17)
            // regression: the first path clashed with Collections/NextAfter/{id} on the server.
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+SmartCollections.swift")
                .contains("path: \"Lumiere/CollectionShelves/\\(id)\""))
        }
        t.test("the server's answer decodes") {
            let json = #"{"Shelves":[{"Name":"Yana Toboso","Ids":["x"]}]}"#
            struct Answer: Decodable { let Shelves: [ServerShelf] }
            let decoded = try? JSONDecoder().decode(Answer.self, from: Data(json.utf8))
            t.expectEqual(decoded?.Shelves.first, ServerShelf(name: "Yana Toboso", ids: ["x"]))
        }
    }
}
