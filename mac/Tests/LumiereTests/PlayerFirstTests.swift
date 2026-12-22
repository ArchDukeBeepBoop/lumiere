import Foundation
import TestKit
import LumiereKit

@MainActor
func registerPlayerFirstTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    await t.suite("Player first") { t in
        await t.test("regression: background work waits until playback stops, then goes on") {
            var checks = 0
            let waited = await PlayerFirst.holdWhilePlaying({ checks += 1; return checks < 4 }, sleep: { _ in })
            t.expect(waited, "it held while something played")
            t.expectEqual(checks, 4, "and went on the moment playback stopped")
            let idle = await PlayerFirst.holdWhilePlaying({ false }, sleep: { _ in })
            t.expect(!idle, "with nothing playing nothing waits")
        }
        t.test("regression: the feed, the Dock menu and the change watch hold while media plays") {
            t.expect(source("Sources/Lumiere/AppModel+ChangeFeed.swift").contains("PlayerFirst.holdWhilePlaying"),
                     "the feed took in a change every ten seconds behind the film")
            t.expect(source("Sources/Lumiere/Shell/ShellView.swift").contains("if !app.isPresentingMedia { await DockMenu.refresh(app) }"))
            t.expect(source("Sources/Lumiere/AppModel+ChangeWatch.swift").contains("!self.isPresentingMedia"))
        }
    }
}

@MainActor
func registerHardwareDecodeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Hardware decoding") { t in
        t.test("regression: copy-back follows zero-copy, so a refused zero-copy no longer means software") {
            t.expectEqual(HardwareDecode.preferred, "videotoolbox,videotoolbox-copy")
            t.expect(HardwareDecode.preferred.hasPrefix("videotoolbox,"), "zero-copy is still tried first")
            t.expectEqual(HardwareDecode.mpvValue(softwareFilters: true), "videotoolbox-copy")
            t.expectEqual(HardwareDecode.mpvValue(softwareFilters: false), HardwareDecode.preferred)
        }
        t.test("regression: the engine sets hwdec only through HardwareDecode") {
            let options = source("Sources/LumierePlayer/MPVEngine+Options.swift")
            let video = source("Sources/LumierePlayer/MPVEngine+Video.swift")
            t.expect(options.contains(#"setOption("hwdec", HardwareDecode.preferred)"#))
            t.expect(video.contains("HardwareDecode.mpvValue(softwareFilters:"))
            for text in [options, video] {
                t.expect(!text.contains(#""hwdec", "videotoolbox")"#), "zero-copy alone decoded everything in software")
            }
        }
    }
}

@MainActor
func registerMetalVideoTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Metal video") { t in
        t.test("Metal hands mpv the view and its own GPU output; OpenGL keeps the render API") {
            let metal = Dictionary(uniqueKeysWithValues: MPVVideoOutput.options(metal: true, windowID: "42"))
            t.expectEqual(metal["wid"], "42")
            t.expectEqual(metal["vo"], "gpu-next")
            t.expectEqual(metal["gpu-context"], "macvk")
            t.expectEqual(MPVVideoOutput.options(metal: false, windowID: "42").map(\.0), ["vo"])
            t.expect(!Preference.metalVideo.defaultValue,
                     "regression: Metal opened a second mpv window — off until mpv embeds by wid")
        }
        t.test("regression: under Metal there is no render context, and the view outlives mpv") {
            let options = source("Sources/LumierePlayer/MPVEngine+Options.swift")
            t.expect(options.contains("try view.surface?.createRenderContext(mpv: handle)"),
                     "an OpenGL render context under Metal would draw twice into one view")
            let close = source("Sources/LumierePlayer/MPVEngine+Transport.swift")
            t.expect(close.contains("closing.keep(view)"), "mpv draws into the view until shutdown; freeing it first crashes")
            t.expect(source("Sources/LumierePlayer/MPVEngine+Events.swift").contains("closing.releaseView()"))
            t.expect(!source("Sources/Lumiere/Settings/SettingsView+Playback.swift").contains("MetalVideoToggle()"),
                     "regression: a switch that can only show the film twice is not offered")
        }
    }
}

@MainActor
func registerMPVNeverBlocksTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("mpv never blocks the main thread") { t in
        // regression: under Metal the first video hung the app. mpv's video
        // output waited on the main thread, its core on the video output, and
        // the main thread on the core (reloadTracks → mpv_get_property).
        t.test("regression: questions to mpv are asked off the main thread; sets and commands never wait") {
            let bridge = source("Sources/LumierePlayer/MPVBridge.swift")
            t.expect(bridge.contains("func stringProperty(_ name: String) async -> String?"))
            t.expect(bridge.contains("func intProperty(_ name: String) async -> Int64?"))
            t.expect(bridge.contains("func doubleProperty(_ name: String) async -> Double?"))
            t.expect(bridge.contains("Self.queries.async"), "asked on the query queue")
            t.expect(bridge.contains("mpv_set_property_async(") && !bridge.contains("mpv_set_property_string("),
                     "a property set must not wait for the core")
            t.expect(bridge.contains("command(arguments, on: handle, async: true)"), "commands must not wait")
            t.expect(source("Sources/LumierePlayer/MPVEngine+Transport.swift").contains(#"command(["quit"], on: handle, async: true)"#))
            t.expect(source("Sources/LumierePlayer/MPVEngine+Events.swift").contains("MPVEngine.drainQueries()"),
                     "no question may reach a destroyed handle")
        }
        t.test("the log is stamped in the Mac's own time, with its offset") {
            let date = Date(timeIntervalSince1970: 1_764_594_300) // 2025-12-01T13:05:00Z
            t.expectEqual(Diagnostics.stamp(date, zone: TimeZone(identifier: "America/Toronto")!),
                          "2025-12-01T08:05:00-05:00")
            t.expect(!Diagnostics.stamp(Date(), zone: TimeZone(identifier: "America/Toronto")!).hasSuffix("Z"))
        }
    }
}

@MainActor
func registerTrackWaitTests(_ t: TestRunner) {
    t.suite("Waiting for tracks") { t in
        t.test("regression: a resumed film waits for its tracks instead of giving up at once") {
            t.expect(!TrackWait.shouldStop(hasAudio: false, playingFor: 0),
                     "playing from 877 s is not two seconds of silence")
            t.expect(!TrackWait.shouldStop(hasAudio: false, playingFor: nil), "not yet playing: keep waiting")
            t.expect(TrackWait.shouldStop(hasAudio: true, playingFor: nil), "tracks arrived: done")
            t.expect(TrackWait.shouldStop(hasAudio: false, playingFor: 2), "a silent file is let go")
        }
        t.test("regression: the player decides with TrackWait, not with the position") {
            let root = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            let text = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/Lumiere/Player/PlayerModel+Controls.swift"), encoding: .utf8)) ?? ""
            t.expect(text.contains("TrackWait.shouldStop("))
            t.expect(!text.contains("if duration > 0, position > 1 { return }"))
        }
    }
}

@MainActor
func registerOffMainVideoTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Video drawn off the main thread") { t in
        t.test("the picture is drawn by a Core Animation layer on its own queue, by default") {
            t.expect(Preference.videoOffMain.defaultValue)
            let host = source("Sources/LumierePlayer/MPVHostView.swift")
            t.expect(host.contains("surface = MPVLayerView()") && host.contains("surface = MPVVideoView()"), "the main-thread view stays as the fallback")
            let layer = source("Sources/LumierePlayer/MPVVideoLayer.swift")
            t.expect(layer.contains("class MPVVideoLayer: CAOpenGLLayer"))
            t.expect(layer.contains("Self.queue.async"), "frames are drawn on the drawing queue")
        }
        t.test("regression: drawing never waits on the main thread, and closing frees before mpv goes") {
            let layer = source("Sources/LumierePlayer/MPVVideoLayer.swift")
            t.expect(!layer.contains("DispatchQueue.main"), "a draw that waits on the main thread is the old freeze")
            t.expect(layer.contains("CGLLockContext(ctx)"), "a resize draws on the main thread too: one draw at a time")
            t.expect(layer.contains("mpv_render_context_set_update_callback(render, nil, nil)"),
                     "no frame may be asked for once the context is going")
            t.expect(!layer.contains("@unchecked Sendable"), "CLAUDE.md: no papering over")
            let close = source("Sources/LumierePlayer/MPVEngine+Transport.swift")
            t.expect(close.contains("closing.hand(view.surface?.closingRenderer)") && close.contains("view.surface?.destroyRenderContext()"))
            t.expect(source("Sources/Lumiere/Settings/SettingsView+Playback.swift").contains("OffMainVideoToggle()"),
                     "the main-thread path stays a choice in Settings")
        }
    }
}
