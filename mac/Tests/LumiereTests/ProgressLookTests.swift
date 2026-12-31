import Foundation
import LumiereKit
import TestKit

/// Continue Watching and Up Next were the same card (2026-12-26).
@MainActor
func registerProgressLookTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Continue Watching and Up Next are told apart") { t in
        t.test("film and poster unless another is picked, and an unknown choice is not a blank row") {
            t.expectEqual(ProgressLook.inUse(stored: Preference.progressLook.defaultValue, inRoom: false), .film)
            t.expectEqual(ProgressLook.inUse(stored: "nonsense", inRoom: false), .film)
            for look in ProgressLook.allCases {
                t.expectEqual(ProgressLook.inUse(stored: look.rawValue, inRoom: false), look)
            }
            t.expect(RoomPreferences.keys.contains(Preference.progressLook.name))
        }
        t.test("the private room keeps its stills") {
            t.expect(ProgressLook.allCases.allSatisfy { ProgressLook.inUse(stored: $0.rawValue, inRoom: true) == .plain })
        }
        t.test("a ticket is torn where you stopped, with room to read both halves") {
            t.expectEqual(ProgressLook.tear(at: 0.6), 0.6)
            t.expectEqual(ProgressLook.tear(at: 0.02), 0.4)
            t.expectEqual(ProgressLook.tear(at: 0.98), 0.72)
            t.expectEqual(ProgressLook.tear(at: nil), 0.4)
        }
        t.test("regression: both layouts draw both rows through the one shelf") {
            for layout in ["ClassicHomeView+Rows", "HeroHomeView+Rows"] {
                let rows = source("Sources/Lumiere/Home/\(layout).swift")
                t.expectEqual(rows.components(separatedBy: "ProgressShelf(row: ").count - 1, 2)
                t.expect(!rows.contains("WideCard("))
            }
        }
        t.test("a card for the next episode keeps the shared menu and holds covers back") {
            let card = source("Sources/Lumiere/Design/Cards/UpNextCard.swift")
            t.expect(card.contains("MetadataContextMenu(actions: metadata)"))
            t.expectEqual(card.components(separatedBy: ".coverHeldBack(").count - 1, 2)
        }
    }
}
