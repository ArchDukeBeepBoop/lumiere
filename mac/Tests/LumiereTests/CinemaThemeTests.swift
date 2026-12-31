import Foundation
import LumiereKit
import TestKit

/// The identity's palette (IDENTITY.md §2).
@MainActor
func registerCinemaThemeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let room = CinemaTheme.room, page = CinemaTheme.programme
    let lamp = AccentTheme.lamp.values

    t.suite("The cinema palette") { t in
        t.test("the room is warm black, not navy; light is white paper") {
            t.expectEqual(room[0x13162A], 0x121110)
            t.expect(page[0xFFFFFF] == nil, "the page stays white")
            // Warm: red at least blue in every room grey, unlike the navy it replaces.
            for (_, warm) in room { t.expect((warm >> 16) & 0xFF >= warm & 0xFF, String(warm, radix: 16)) }
        }
        t.test("every text colour reads on every ground, in both appearances") {
            let darkGrounds = [room[0x13162A]!, room[0x191C33]!, room[0x21253F]!]
            for text in [room[0xF3F4FA]!, room[0xADB0C6]!, room[0x8A8EA8]!, lamp.bright] {
                for ground in darkGrounds { t.expect(Contrast.ratio(text, ground) >= 4.5, "\(String(text, radix: 16)) on \(String(ground, radix: 16))") }
            }
            let lightGrounds: [UInt32] = [0xFFFFFF, page[0xF2F2F4]!, page[0xF5F5F7]!]
            for text in [page[0x1D1D1F]!, page[0x5C5C63]!, page[0x86868C]!, lamp.strong] {
                for ground in lightGrounds { t.expect(Contrast.ratio(text, ground) >= 4.5, "\(String(text, radix: 16)) on \(String(ground, radix: 16))") }
            }
        }
        // regression: the old light grey was 3.6:1 on white, below AA (2026-12-19).
        t.test("regression: light mode's muted grey passes AA, which the old one did not") {
            t.expect(Contrast.ratio(0x86868C, 0xFFFFFF) < 4.5)
            t.expect(Contrast.ratio(page[0x86868C]!, 0xFFFFFF) >= 4.5)
        }
        t.test("the lamp is the default accent, indigo a choice, and it stands down in Paper and the room") {
            t.expectEqual(AccentTheme.allCases.first, .lamp)
            t.expectEqual(AccentTheme.prism.title, "Indigo")
            t.expect(source("Sources/LumiereKit/Library/AccentTheme.swift").contains("?? .lamp"))
            let colour = source("Sources/Lumiere/Design/Theme+Colour.swift")
            t.expect(colour.contains("let lampAllowed = !RoomTheme.isOn && !PaperTheme.isOn"))
            t.expect(colour.contains("CinemaTheme.dark(dark)"))
        }
        t.test("navy stays a choice, in Settings and the View menu") {
            t.expect(SettingsBook.setting(PaperTheme.storageKey)?.describe(.text(CinemaTheme.navy)) == "Navy")
            t.expect(source("Sources/Lumiere/Menu/LibraryCommands.swift").contains("CinemaTheme.navy"))
        }
        t.test("Black's greys are the cinema's, and its page still black") {
            t.expectEqual(BlackTheme.ink[0x13162A], 0x000000)
            // A panel on Black is the room's own black, one step above true black.
            t.expectEqual(BlackTheme.ink[0x21253F], room[0x13162A])
            t.expectEqual(BlackTheme.ink[0x8A8EA8], room[0x8A8EA8])
        }
    }
}
