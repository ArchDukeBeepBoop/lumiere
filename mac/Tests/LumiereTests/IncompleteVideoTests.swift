import Foundation
import GRDB
import LumiereKit
import TestKit

/// The symbol on videos whose file is not all there.
@MainActor
func registerIncompleteVideoTests(_ t: TestRunner) async {
    await t.suite("Incomplete videos") { t in
        func item(_ missing: String?) throws -> ItemRecord {
            let field = missing.map { #","LumiereMissing":"\#($0)""# } ?? ""
            let json = #"{"Id":"a","Name":"x","Type":"Episode"\#(field)}"#
            return ItemRecord(from: try JSONDecoder().decode(JellyfinItem.self, from: Data(json.utf8)), serverId: "s", syncedAt: Date())
        }
        await t.test("what the server found reaches the card, and a file that came back whole loses it") {
            let database = try LibraryDatabase(inMemory: true)
            func note() async throws -> String? {
                try await database.writer.read { try ItemRecord.fetchOne($0, key: "a") }?.incompleteNote
            }
            for (missing, words) in [("empty", "empty"), ("holes", "missing"), ("cut", "cut short"), ("something new", "not complete")] {
                try await database.writer.write { [record = try item(missing)] in try record.save($0) }
                let said = try await note()
                t.expect(said?.contains(words) == true, "\(missing): \(said ?? "nothing")")
            }
            try await database.writer.write { [record = try item(nil)] in try record.save($0) }
            t.expectNil(try await note())
        }
        t.test("every picture of a video carries the mark, and a switch turns it off") {
            let root = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("Sources/Lumiere")
            func source(_ path: String) -> String {
                (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
            }
            let pictures = ["Design/Cards.swift": 1, "Design/Cards/CardFace.swift": 1, "Design/WideCard.swift": 1, "Design/ContactCard.swift": 1,
                            "Design/Cards/UpNextCard.swift": 2, "Detail/SeasonEpisodeList+Thumbnail.swift": 1,
                            "Detail/NextInCollectionCard.swift": 1, "Home/ContinueFranchiseBanner.swift": 1]
            for (file, count) in pictures {
                t.expectEqual(source(file).components(separatedBy: ".incompleteMark(").count - 1, count, file)
            }
            for file in ["Design/ContactCard.swift", "Library/ServerBrowserView+Rows.swift", "Library/FolderBrowserView+List.swift",
                         "Library/FolderBrowserView+Columns.swift", "Home/HomeView+Compact.swift"] {
                t.expect(source(file).contains("IncompleteMark(item:"), file)
            }
            t.expect(source("Design/IncompleteMark.swift").contains("if isOn, let note"))
            t.expect(Preference.marksIncompleteVideos.defaultValue)
        }
    }
}
