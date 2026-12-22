import Foundation
import LumiereKit
import TestKit

@MainActor
func registerRoomLookTests2(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func parts(_ hex: UInt32) -> (Int, Int, Int) { (Int(hex >> 16 & 0xFF), Int(hex >> 8 & 0xFF), Int(hex & 0xFF)) }
    t.suite("The room's look: warm palette, dimmed covers, a lock in the sidebar") { t in
        t.test("warm leans amber and sits darker; cool keeps its faint blue") {
            let canvas: UInt32 = 0x13162A, text: UInt32 = 0xE8E8EE
            let (wr, _, wb) = parts(RoomTint.map(text, warm: true))
            let (cr, _, cb) = parts(RoomTint.map(text, warm: false))
            t.expect(wr > wb && cb > cr, "warm \(wr)/\(wb), cool \(cr)/\(cb)")
            t.expect(wr + wb < cr + cb, "warm is the darker of the two")
            t.expect(parts(RoomTint.map(canvas, warm: true)).0 >= 0)
            t.expectEqual(RoomTint.map(0xFFFFFF, warm: true) >> 16 & 0xFF, 216, "white clamps, never wraps")
        }
        t.test("the colours follow the setting, and the setting is shared by both rooms on purpose") {
            t.expect(source("Sources/Lumiere/AppModel+Room.swift").contains("RoomTheme.warm.store(Preference.roomThemeWarm.value"))
            t.expect(RoomPreferences.sharedKeys.contains(Preference.roomThemeWarm.name))
            t.expect(RoomPreferences.sharedKeys.contains(Preference.roomDimsCovers.name))
        }
        t.test("a private cover is dimmed when the blur is off, blurred when on, sharp when pointed at") {
            t.expectEqual(CoverVeil.level(blurs: false, dims: true, isPrivate: true, isHovering: false), .dimmed)
            t.expectEqual(CoverVeil.level(blurs: true, dims: true, isPrivate: true, isHovering: false), .blurred)
            t.expectEqual(CoverVeil.level(blurs: true, dims: true, isPrivate: true, isHovering: true), .sharp)
            t.expectEqual(CoverVeil.level(blurs: true, dims: true, isPrivate: false, isHovering: false), .sharp)
            t.expectEqual(CoverVeil.level(blurs: false, dims: false, isPrivate: true, isHovering: false), .sharp)
            t.expect(source("Sources/Lumiere/Design/CoverHoldBack.swift").contains("CoverVeil.level(blurs: blurs, dims: dims"))
        }
        // regression: the hero backdrop stayed at full strength in the room while
        // every cover under it was dimmed (2026-12-14).
        t.test("regression: the hero backdrop is held back like a cover") {
            let hero = source("Sources/Lumiere/Home/HeroBackdrop.swift")
            t.expect(hero.contains(".coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHoveringPicture)")
                     && hero.contains(".onHover { isHoveringPicture = $0 }"))
        }
        t.test("the sidebar marks the room with a lock, only while it is open") {
            t.expect(source("Sources/Lumiere/Shell/PillSidebar.swift")
                .contains("if app.isShowingPrivateLibraries {\n                    Image(systemName: \"lock.fill\")"))
        }
    }
}
