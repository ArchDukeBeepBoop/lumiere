import CoreGraphics
import Foundation
import GRDB
import LumiereKit
import TestKit

/// Each library's titles on the card its kind calls for (2026-12-26).
@MainActor
func registerCardStyleTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    await t.suite("Library cards") { t in
        t.test("a card follows what the title is, and whether it is anime") {
            t.expectEqual(CardStyle.usual(isShow: true, isAnime: true), .volume)
            t.expectEqual(CardStyle.usual(isShow: false, isAnime: true), .cel)
            t.expectEqual(CardStyle.usual(isShow: true, isAnime: false), .tape)
            t.expectEqual(CardStyle.usual(isShow: false, isAnime: false), .ticket)
        }
        t.test("a library's own choice is kept, changed and put back without touching another's") {
            let one = CardStyle.storing(.unit, for: "a", in: "")
            let both = CardStyle.storing(.poster, for: "b", in: one)
            t.expectEqual(CardStyle.picked("a", in: both), .unit)
            t.expectEqual(CardStyle.picked("b", in: both), .poster)
            t.expectEqual(CardStyle.picked("c", in: both), nil)
            t.expectEqual(CardStyle.storing(nil, for: "b", in: both), one)
            t.expectEqual(CardStyle.picked("a", in: "a=nonsense"), nil)
            t.expect(RoomPreferences.keys.contains(Preference.cardStyles.name))
        }
        t.test("a spine is written downwards only in Japanese, and never runs off the end") {
            t.expectEqual(SpineTitle.characters("Monster"), nil)
            t.expectEqual(SpineTitle.characters(nil), nil)
            t.expectEqual(SpineTitle.characters("スーパー"), ["ス", "ー", "パ", "ー"].map { $0 == "ー" ? "｜" : $0 })
            t.expectEqual(SpineTitle.characters(String(repeating: "あ", count: 40))?.count, SpineTitle.most)
            t.expectEqual(SpineTitle.characters("鋼の錬金術師 FULLMETAL ALCHEMIST"), ["鋼", "の", "錬", "金", "術", "師"])
        }
        await t.test("counts leave out specials, and never cross rooms") {
            let (repository, database) = try makeRepository()
            for (show, library) in [("show", "lib"), ("hidden", "private")] {
                try insert(database, id: show, name: show, parentId: library)
                for n in 1...5 {
                    try insert(database, id: "\(show)\(n)", name: "\(n)", parentId: library, played: n == 1)
                }
                try await database.writer.write { db in
                    try db.execute(sql: "UPDATE item SET type = 'Series' WHERE id = ?", arguments: [show])
                    for n in 1...5 {
                        try db.execute(sql: "UPDATE item SET type = 'Episode', seriesId = ?, parentIndexNumber = ? WHERE id = ?",
                                       arguments: [show, n == 5 ? 0 : (n + 1) / 2, "\(show)\(n)"])
                    }
                }
            }
            await repository.setScope(privateIds: ["private"], roomIds: [])
            let counts = try await repository.showCounts(showIds: ["show", "hidden"])
            t.expectEqual(counts, ["show": ShowCounts(seasons: 2, episodes: 4, watched: 1)])
            t.expectEqual(counts["show"]?.left, 3)
            // The server's count of what is left includes specials: "64 episodes · 68 unwatched".
            t.expectEqual(counts["show"]?.line, "2 seasons · 3 unwatched")
            t.expectEqual(ShowCounts(seasons: 1, episodes: 12, watched: 12).line, "1 season")
            t.expectEqual(ShowCounts(seasons: 0, episodes: 0, watched: 0).share, 0)
        }
        t.test("a pencil drawing marks edges and leaves flat ground clear") {
            let w = 80, h = 120
            let space = CGColorSpaceCreateDeviceRGB()
            guard let context = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return t.expect(false) }
            context.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
            context.fill(CGRect(x: 0, y: 0, width: w, height: h))
            context.setFillColor(CGColor(red: 0, green: 0, blue: 0, alpha: 1))
            context.fill(CGRect(x: 40, y: 0, width: 2, height: h))
            guard let image = context.makeImage(), let drawn = PencilSketch.draw(image),
                  let data = drawn.dataProvider?.data as Data? else { return t.expect(false, "no drawing") }
            t.expect(data[60 * w + 40] > 150, "the line is drawn")
            t.expectEqual(data[60 * w + 15], 0, "paper is clear")
        }
        t.test("drawings are bounded and dropped on a room change; the picker is not shown in the room") {
            t.expect(source("Sources/Lumiere/Design/Cards/CelCard.swift").contains("totalCostLimit"))
            t.expect(source("Sources/Lumiere/RoomShared.swift").contains("PencilDrawings.shared.clear()"))
            t.expect(source("Sources/Lumiere/Settings/SettingsView+General.swift")
                .contains("if !app.isShowingPrivateLibraries { LibraryCardsCard("))
        }
    }
}
