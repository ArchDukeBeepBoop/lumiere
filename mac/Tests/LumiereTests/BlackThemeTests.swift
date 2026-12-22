import Foundation
import LumiereKit
import TestKit

@MainActor
func registerBlackThemeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Black theme") { t in
        // regression: there was no true-black background for OLED screens (2026-12-16).
        t.test("regression: the page and the sidebar are true black, panels stay apart") {
            t.expectEqual(BlackTheme.map(0x13162A), 0x000000, "canvas")
            t.expectEqual(BlackTheme.map(0x191C33), 0x000000, "chrome")
            t.expect(BlackTheme.map(0x21253F) != 0x000000, "a card still reads as a card")
            t.expect(BlackTheme.map(0x21253F) != BlackTheme.map(0x2D3150))
            t.expectEqual(BlackTheme.map(0xE24B4A), 0xE24B4A, "danger keeps its meaning")
        }
        // regression: in the private room the page was the room's warm grey, not black (2026-12-16).
        t.test("regression: the room on Black keeps the black, and tints the rest") {
            let warm: (UInt32) -> UInt32 = { RoomTint.map($0, warm: true) }
            t.expect(RoomTint.map(0x000000, warm: true) != 0x000000, "the room's tint alone lifts black")
            t.expectEqual(BlackTheme.inRoom(0x13162A, room: warm), 0x000000, "canvas")
            t.expectEqual(BlackTheme.inRoom(0x191C33, room: warm), 0x000000, "chrome")
            t.expectEqual(BlackTheme.inRoom(0x21253F, room: warm), warm(0x111113), "a panel takes the room's tint")
            t.expect(source("Sources/Lumiere/Design/Theme+Colour.swift")
                .contains("BlackTheme.isOn ? BlackTheme.inRoom(dark, room: RoomTheme.map)"))
        }
        t.test("always dark, never see-through, chosen like Paper") {
            t.expect(!BlackTheme.allowsGlass(BlackTheme.black))
            t.expect(!BlackTheme.allowsGlass(PaperTheme.paper))
            t.expect(BlackTheme.allowsGlass("standard"))
            let root = source("Sources/Lumiere/RootView.swift")
            t.expect(root.contains("isGlass && BlackTheme.allowsGlass(theme)"))
            t.expect(root.contains("theme == BlackTheme.black ? .dark"))
            t.expect(source("Sources/Lumiere/Design/Theme+Colour.swift").contains("BlackTheme.map(dark)"))
            t.expect(source("Sources/Lumiere/Design/LiquidGlass.swift").contains(#"Text("Black").tag(BlackTheme.black)"#))
            // Same key as Paper: shared on purpose, the room draws its own palette over it.
            t.expect(RoomPreferences.sharedKeys.contains(PaperTheme.storageKey))
        }
    }
}
