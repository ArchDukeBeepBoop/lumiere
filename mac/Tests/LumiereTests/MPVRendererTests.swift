import Foundation
import TestKit
import LumiereKit

/// The video is drawn on the main thread, and must stay there.
@MainActor
func registerMPVRendererTests(_ t: TestRunner) {
    t.suite("Video drawing") { t in
        t.test("regression: no render thread shares the view's GL context with AppKit") {
            // A render thread held the CGL lock across every swap; AppKit takes the
            // same lock on the main thread whenever the view's geometry changes.
            // Resizing stalled the app for seconds, and closing a playing video
            // froze it with the sound still going. Read from the source, as the
            // server-level check is, because the renderer cannot be loaded here.
            let renderer = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("Sources/LumierePlayer/MPVRenderer.swift")
            guard let source = try? String(contentsOf: renderer, encoding: .utf8) else {
                t.expect(false, "MPVRenderer.swift not found at \(renderer.path)")
                return
            }
            t.expect(!source.contains("Thread {") && !source.contains("Thread("),
                     "MPVRenderer starts a thread of its own again")
            t.expect(source.contains("@MainActor\nfinal class MPVRenderer"),
                     "MPVRenderer must be main-actor isolated")
        }
    }
}
