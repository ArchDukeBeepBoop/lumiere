import Foundation
import LumiereKit
import TestKit

/// The programme (IDENTITY.md §5).
@MainActor
func registerProgrammeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The programme") { t in
        t.test("each kind of row has its label; navigation rows and the hero have none") {
            t.expectEqual(ProgrammeLabel.text(for: .continueWatching, shown: true), "NOW SHOWING")
            t.expectEqual(ProgrammeLabel.text(for: .nextUp, shown: true), "NEXT")
            t.expectEqual(ProgrammeLabel.text(for: .latest(libraryId: "a"), shown: true), "NEW ARRIVALS")
            t.expectEqual(ProgrammeLabel.text(for: .topAnime, shown: true), "RANKED")
            t.expectEqual(ProgrammeLabel.text(for: .genres, shown: true), nil)
            t.expectEqual(ProgrammeLabel.text(for: .spotlight, shown: true), nil)
            t.expectEqual(ProgrammeLabel.text(for: .continueWatching, shown: false), nil)
            t.expect(RoomPreferences.keys.contains(Preference.programmeLabels.name))
        }
        t.test("every layout labels its rows, through the one shelf header") {
            for file in ["HeroHomeView", "ClassicHomeView", "HomeView+Compact"] {
                t.expect(source("Sources/Lumiere/Home/\(file).swift")
                    .contains(".programmeLabel(for: section, shown: programmeLabels)"), file)
            }
            t.expect(source("Sources/Lumiere/Design/Cards+ShelfTitle.swift").contains("ProgrammeEyebrow(text: label)"))
        }
        t.test("the marquee is for the one title a page is about") {
            let hero = source("Sources/Lumiere/Home/HeroBackdrop.swift")
            t.expect(hero.contains(".font(Theme.Font.marqueeHero)"))
            t.expect(hero.contains("ProgrammeLabel.tonight"))
            // Nowhere else in the app.
            let marqueeUsers = ["Home/HeroBackdrop.swift"]
            let all = (try? FileManager.default.subpathsOfDirectory(atPath: root.appendingPathComponent("Sources/Lumiere").path)) ?? []
            for path in all where path.hasSuffix(".swift") && !marqueeUsers.contains(path) && !path.hasSuffix("Theme.swift") {
                t.expect(!source("Sources/Lumiere/" + path).contains("Font.marquee"), path)
            }
        }
        // regression: white on the lamp's light amber would not read (2026-12-19).
        t.test("regression: the unwatched count reads on the lamp, in both appearances") {
            let room = CinemaTheme.room, page = CinemaTheme.programme
            t.expectEqual(room[0xF08A2E], AccentTheme.lamp.values.bright)
            t.expect(Contrast.ratio(0x121110, room[0xF08A2E]!) >= 4.5)
            t.expect(Contrast.ratio(0xFFFFFF, room[0xF08A2E]!) < 4.5, "why the dark text")
            t.expect(Contrast.ratio(0xFFFFFF, page[0xF07B22]!) >= 4.5)
            t.expect(source("Sources/Lumiere/Design/Theme+Scale.swift").contains("NSColor(hex: 0x121110)"))
        }
        t.test("the badges are one quiet style, and still read") {
            let room = CinemaTheme.room
            t.expectEqual(room[0xCBC6FF], room[0x9FD8C4])
            t.expectEqual(room[0x9FD8C4], room[0x9FC2E8])
            t.expect(Contrast.ratio(room[0xCBC6FF]!, room[0x13162A]!) >= 4.5)
        }
    }
}
