import Foundation
import LumiereKit
import TestKit

/// The YouTube-style transport bar (2026-12-20).
@MainActor
func registerPlayerBarTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The player's bar") { t in
        let bar = source("Sources/Lumiere/Player/PlayerControls.swift")
        t.test("one row: play, next, volume and time left; episodes, captions, settings, PiP, full screen right") {
            for piece in ["togglePlayPause", "nextEpisode", "volumeControl(", "timeText", "toggleCaptions()",
                          "gearshape.fill", "onPictureInPicture", "onToggleFullScreen"] {
                t.expect(bar.contains(piece), piece)
            }
        }
        // regression: fifteen buttons on the bar, three of them for the same panel's choices (2026-12-20).
        t.test("regression: what left the bar stays off it") {
            for gone in ["Previous chapter", "Next chapter", "skipButton(", "speedPill", "trackSummaryButton",
                         "Subtitle timing", "Previous episode", "primaryFill"] {
                t.expect(!bar.contains(gone), "back on the bar: \(gone)")
            }
            t.expect(bar.components(separatedBy: "gearshape").count == 2, "one settings button")
        }
        t.test("what left is still reachable: the panel opens the deeper settings, the time keeps 'ends at'") {
            t.expect(source("Sources/Lumiere/Player/PlayerTrackPanel.swift").contains("onMoreSettings"))
            t.expect(source("Sources/Lumiere/Player/PlayerView+Chrome.swift").contains("onMoreSettings: { openTab = nil; showsSettings = true }"))
            t.expect(bar.contains("endsAtText"))
            t.expect(source("Sources/Lumiere/Menu/PlaybackMenuController.swift").contains("SkipInterval"))
        }
        // regression: More in the panel's header pushed the fixed-size tabs past its
        // edge, cutting letters off (2026-12-20).
        t.test("regression: the settings panel's tabs give way instead of overflowing its edge") {
            let panel = source("Sources/Lumiere/Player/PlayerTrackPanel.swift")
            t.expect(!panel.contains(".fixedSize()\n"), "fixed-size tabs run past the panel's edge")
            t.expect(panel.contains("moreRow("), "More belongs in its own row, not the header")
            let header = panel.components(separatedBy: "private var header: some View {").last ?? ""
            t.expect(!header.prefix(900).contains("onMoreSettings"), "More is back in the header")
        }
        // regression: the panel's tabs, measured by ViewThatFits on SwiftUI's
        // display-link thread, called main-actor label closures there and the
        // app crashed opening the gear panel (_dispatch_assert_queue_fail, 2026-12-20).
        t.test("regression: the tab control's labels cannot inherit the main actor") {
            let glass = source("Sources/Lumiere/Player/PlayerGlass.swift")
            t.expect(glass.contains("let title: @Sendable (Item) -> String"))
            t.expect(glass.contains("var icon: (@Sendable (Item) -> String)?"))
            let panel = source("Sources/Lumiere/Player/PlayerTrackPanel.swift")
            let code = panel.split(separator: "\n").filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }.joined()
            t.expect(!code.contains("ViewThatFits"), "ViewThatFits measures off the main thread")
        }
        // regression: "Resuming from 9:51 — Start Over" sat over the panel's
        // More settings row (2026-12-20).
        t.test("regression: the corner prompt steps aside while a panel is open") {
            let chrome = source("Sources/Lumiere/Player/PlayerView+Chrome.swift")
            t.expect(chrome.contains("let panelOpen = openTab != nil || showsQueue || showsSettings"))
            t.expect(chrome.contains("upNext(model) != nil || panelOpen ? [] : model.activePrompts"))
        }
        // regression: an empty strip holding only close, minimise and zoom ran
        // across the top of the library, and over the player (2026-12-20).
        t.test("regression: the window has no title bar strip, in the library or the player") {
            let app = source("Sources/Lumiere/LumiereApp.swift")
            t.expect(app.contains(".windowStyle(.hiddenTitleBar)"))
            t.expect(!app.contains("windowToolbarStyle"), "a toolbar style brings the strip back")
            let chrome = source("Sources/Lumiere/Player/WindowChrome.swift")
            t.expect(chrome.contains("window.titlebarAppearsTransparent = true"))
            t.expect(chrome.contains("window.toolbar?.isVisible = false"))
            t.expect(!chrome.contains("immersive"), "the strip must not depend on playback")
            t.expect(source("Sources/Lumiere/Shell/ShellView.swift").contains(".background(WindowChrome())"))
        }
        // regression: with the title bar hidden, the traffic lights and a stray
        // back arrow still sat over the top of every film (2026-12-20).
        t.test("regression: the window's buttons fade with the player's controls") {
            let chrome = source("Sources/Lumiere/Player/WindowChrome.swift")
            t.expect(chrome.contains("struct WindowButtons"))
            t.expect(chrome.contains("static func dismantleNSView"), "the library must get its buttons back")
            t.expect(chrome.contains("set(true, in: window)"))
            t.expect(source("Sources/Lumiere/Player/PlayerView+Chrome.swift").contains(".background(WindowButtons(shown: showsChrome))"))
        }
        // regression: the library pages' header was a glass panel over the grid,
        // which the Director did not want (2026-12-20).
        t.test("regression: the library header is flat, not glass") {
            let bar = source("Sources/Lumiere/Library/LibraryGridView+Toolbar.swift")
            t.expect(!bar.contains(".liquidGlass("))
            t.expect(bar.contains(".background(Theme.Palette.canvas)"))
        }
        // regression: the Up Next stage's Keep Watching sat where the taller
        // transport bar draws, and the bar took its clicks (2026-12-21).
        t.test("regression: the Next card sits above the bar, where nothing covers it") {
            let chrome = source("Sources/Lumiere/Player/PlayerView+Chrome.swift")
            t.expect(chrome.contains("if let next = upNext(model), !panelOpen {"))
            let card = chrome.components(separatedBy: "if let next = upNext(model)").last ?? ""
            t.expect(card.prefix(1500).contains(".padding(.bottom, Theme.PlayerMetric.promptLift)"), "not lifted clear of the bar")
            t.expect(card.prefix(1500).contains(".zIndex(2)"), "not above the chrome")
            t.expect(card.prefix(1500).contains("onKeepWatching: { model.watchesCreditsOf = model.itemId }"))
            let view = source("Sources/Lumiere/Player/PlayerView.swift")
            t.expect(!view.contains("UpNextStage("), "the stage is back under the chrome")
            t.expect(!view.contains("playerSize.width * 0.4"), "the picture still steps back into the corner")
        }
        t.test("the house lights come up a little at the credits, and only when they are on") {
            t.expectEqual(HouseLights.creditsOpacity(enabled: false), 0)
            t.expect(HouseLights.creditsOpacity(enabled: true) > 0 && HouseLights.creditsOpacity(enabled: true) < 0.5)
        }
        t.test("the title over the film is text, not logo artwork") {
            t.expect(!source("Sources/Lumiere/Player/PlayerTitleBar.swift").contains("model.logo"))
        }
    }
}
