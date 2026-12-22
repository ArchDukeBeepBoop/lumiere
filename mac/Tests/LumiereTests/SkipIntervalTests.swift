import AppKit
import Foundation
import TestKit
import LumiereKit

/// How far the skip buttons jump. See `SkipInterval`.
@MainActor
func registerSkipIntervalTests(_ t: TestRunner) {
    t.suite("Skip buttons' interval") { t in
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        func source(_ path: String) -> String {
            (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
        }

        t.test("regression: the skip buttons jump by the setting, not a fixed 15") {
            for seconds in SkipInterval.choices {
                t.expectEqual(SkipInterval.offset(seconds, forward: true), Double(seconds))
                t.expectEqual(SkipInterval.offset(seconds, forward: false), -Double(seconds))
            }
            t.expectEqual(SkipInterval.choices, [5, 10, 15])
            // Untouched, nothing changes: 15 is what the button beside Play always did.
            t.expectEqual(Preference.skipSeconds.defaultValue, 15)
        }
        t.test("every interval Settings offers has its arrow, both ways") {
            // A choice without a symbol would draw an empty button.
            for seconds in SkipInterval.choices {
                for forward in [false, true] {
                    let name = SkipInterval.symbol(seconds, forward: forward)
                    t.expect(NSImage(systemSymbolName: name, accessibilityDescription: nil) != nil,
                             "no SF Symbol named \(name)")
                }
            }
        }
        t.test("a stored value Settings does not offer reads as the default") {
            t.expectEqual(SkipInterval.seconds(stored: 5), 5)
            t.expectEqual(SkipInterval.seconds(stored: 10), 10)
            for stray in [0, 7, 30, -5] {
                t.expectEqual(SkipInterval.seconds(stored: stray), 15)
            }
        }
        t.test("the menu and the tooltips say the interval they jump") {
            t.expectEqual(SkipInterval.menuTitle(10, forward: true), "Skip Forward 10 Seconds")
            t.expectEqual(SkipInterval.menuTitle(5, forward: false), "Skip Back 5 Seconds")
            t.expectEqual(SkipInterval.help(5, forward: true), "Forward 5 seconds")
        }
        t.test("regression: no skip button keeps a number of its own") {
            // 15 beside Play and in the menu, 10 in picture in picture: one button in
            // three places, disagreeing, and none of them a setting.
            let fixed: [(String, [String])] = [
                // The bar's skip buttons left with the YouTube-style bar (2026-12-20);
                // PlayerBarTests keeps them off it.
                ("Sources/Lumiere/Player/PiPControls.swift",
                 ["gobackward.10", "goforward.10", "position - 10", "position + 10"]),
                ("Sources/Lumiere/Menu/PlaybackMenuController.swift",
                 ["15 Seconds", ".skip(15)", ".skip(-15)"]),
            ]
            for (path, numbers) in fixed {
                let file = source(path)
                t.expect(!file.isEmpty, "\(path) moved — point this test at it")
                t.expect(file.contains("SkipInterval"), "\(path) no longer asks SkipInterval")
                for number in numbers {
                    t.expect(!file.contains(number), "\(path) has its own skip again: \(number)")
                }
            }
        }
        t.test("regression: Control Center's skip buttons follow a change without a relaunch") {
            // The handlers are registered once per launch, and captured the step then.
            let nowPlaying = source("Sources/Lumiere/Player/NowPlaying.swift")
            t.expect(!nowPlaying.isEmpty, "NowPlaying.swift moved — point this test at it")
            t.expect(!nowPlaying.contains("let step ="), "a step captured at registration again")
            t.expect(!nowPlaying.contains("seekStepSeconds"),
                     "Control Center's skip buttons follow the arrow keys again")
            t.expect(nowPlaying.contains("SkipInterval.current"))
        }
        t.test("Settings offers it, resets it, lists it once changed, and keeps it per room") {
            t.expect(source("Sources/Lumiere/Settings/SettingsView+Playback.swift").contains("SkipInterval.choices"))
            t.expect(source("Sources/Lumiere/Settings/SettingsReset.swift").contains("Preference.skipSeconds.name"))
            t.expect(source("Sources/Lumiere/Settings/SettingsCatalog.swift").contains("Preference.skipSeconds"))
            t.expect(RoomPreferences.keys.contains(Preference.skipSeconds.name),
                     "the private room would share the main room's interval")
        }
    }
}
