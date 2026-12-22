import Foundation
import LumiereKit
import TestKit

/// Phase 5 of IDENTITY.md: the house lights (2026-12-20).
@MainActor
func registerHouseLightsTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("House lights") { t in
        t.test("down slow, up faster, the picture between") {
            t.expectEqual(HouseLights.duration(.down, reduceMotion: false, enabled: true), 0.45)
            t.expectEqual(HouseLights.duration(.up, reduceMotion: false, enabled: true), 0.30)
            t.expectEqual(HouseLights.duration(.picture, reduceMotion: false, enabled: true), 0.25)
        }
        t.test("Reduce Motion is one short crossfade; off is no animation at all") {
            for change in [HouseLights.Change.down, .up, .picture] {
                t.expectEqual(HouseLights.duration(change, reduceMotion: true, enabled: true), 0.15)
                t.expect(HouseLights.duration(change, reduceMotion: false, enabled: false) == nil)
                t.expect(HouseLights.duration(change, reduceMotion: true, enabled: false) == nil)
            }
        }
        t.test("regression: the sidebar dims on a title's page but never vanishes, and never while open") {
            t.expectEqual(HouseLights.sidebarOpacity(onTitle: true, sidebarOpen: false, enabled: true), HouseLights.dimLevel)
            t.expect(HouseLights.dimLevel > 0, "a sidebar at 0% is a way back you cannot find")
            t.expectEqual(HouseLights.sidebarOpacity(onTitle: true, sidebarOpen: true, enabled: true), 1)
            t.expectEqual(HouseLights.sidebarOpacity(onTitle: false, sidebarOpen: false, enabled: true), 1)
            t.expectEqual(HouseLights.sidebarOpacity(onTitle: true, sidebarOpen: false, enabled: false), 1)
        }
        t.test("a setting of each room's own, in Settings, the catalog and reset") {
            t.expect(RoomPreferences.keys.contains(Preference.houseLights.name))
            t.expect(Preference.houseLights.defaultValue)
            t.expect(source("Sources/Lumiere/Settings/HomeBackdropToggles.swift").contains("Dim the room when a film starts"))
            t.expect(source("Sources/Lumiere/Settings/SettingsCatalog.swift").contains("Preference.houseLights"))
            t.expect(source("Sources/Lumiere/Settings/SettingsReset.swift").contains("Preference.houseLights.name"))
        }
        t.test("wired: title pages dim the sidebar, the player fades through the house lights") {
            let shell = source("Sources/Lumiere/Shell/ShellView.swift")
            t.expect(shell.contains(".onAppear { titlePagesShowing += 1 }"))
            t.expect(shell.contains("onTitle: titlePagesShowing > 0"))
            let sidebar = source("Sources/Lumiere/Shell/PillSidebar.swift")
            t.expect(sidebar.contains("HouseLights.sidebarOpacity(onTitle: onTitle, sidebarOpen: isOpen"))
            t.expect(sidebar.contains("accessibilityReduceMotion"))
            let overlays = source("Sources/Lumiere/Shell/ShellView+Overlays.swift")
            t.expect(overlays.contains("Theme.Motion.houseLights(app.nowPlayingItemId != nil ? .picture : .up"))
        }
        // regression: `.opacity(0.18)` on the pill stopped it taking the pointer
        // and clicks on every title page — the sidebar was unreachable (2026-12-21).
        t.test("regression: the dimmed sidebar still takes the pointer and clicks") {
            let sidebar = source("Sources/Lumiere/Shell/PillSidebar.swift")
            let code = sidebar.split(separator: "\n").filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }.joined(separator: "\n")
            t.expect(!code.contains(".opacity(HouseLights.sidebarOpacity"), "opacity on the pill itself blocks hits")
            t.expect(code.contains(".opacity(1 - HouseLights.sidebarOpacity("))
            t.expect(code.contains(".allowsHitTesting(false)"))
        }
        t.test("still the only motion: no repeating animation anywhere in the looks") {
            let shared = source("Sources/Lumiere/Design/Theme+HouseLights.swift")
            t.expect(!shared.contains("repeatForever"))
            t.expect(!source("Sources/Lumiere/Shell/PillSidebar.swift").contains("repeatForever"))
        }
    }
}
