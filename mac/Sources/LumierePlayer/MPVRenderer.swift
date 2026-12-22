import Foundation
import OpenGL.GL3
import Synchronization
import CMPV
import LumiereKit

/// Draws mpv's frames into the view's GL context — on the main thread.
///
/// It drew on a thread of its own for a day (2026-11-11), after VLC's video
/// output, and that froze the app. The render thread held the CGL context lock
/// for the whole of each frame, the swap's wait for the display included, and
/// AppKit takes the same lock on the main thread whenever the view's geometry
/// changes (`-[NSOpenGLView _invalidateGStatesForTree]` → `-[NSOpenGLContext
/// lock]`). Resizing the window stalled the app for four seconds; closing a
/// playing video froze it with the sound still going, because teardown changes
/// the geometry too. Paused, the thread was idle and nothing collided — which
/// is why pausing first always worked. Caught in a live sample on 2026-11-13.
///
/// On the main thread the two can never contend. Drawing off it properly means
/// a layer Core Animation drives (as IINA's CAOpenGLLayer does), not a second
/// thread sharing an NSOpenGLView's context — see `MPVRendererTests`, which
/// keeps the thread from coming back.
@MainActor
final class MPVRenderer {

    private let cgl: CGLContextObj
    private let render: OpaquePointer
    private var width: Int32
    private var height: Int32
    /// Draw even if mpv has no new frame — a resize, a window change.
    private var redraw = false
    /// Not in a window: nothing to draw into.
    private var suspended = false
    private var freed = false
    private(set) var frameCount = 0

    /// A draw is already queued on the main thread; mpv's callbacks between
    /// now and then coalesce into it rather than queueing one each.
    private nonisolated let queued = Atomic<Bool>(false)
    /// Signalled once the render context is freed. mpv's event thread waits on
    /// it before destroying the handle, which must come after.
    private nonisolated let released = DispatchSemaphore(value: 0)

    /// - Parameters:
    ///   - cglAddress: the view's CGL context, as an address.
    ///   - render: mpv's render context, handed over whole: from here on only the
    ///     renderer uses it, registers its callback, and frees it.
    init(cglAddress: Int, render: sending OpaquePointer, width: Int32, height: Int32) {
        self.cgl = CGLContextObj(bitPattern: cglAddress)!
        self.render = render
        self.width = width
        self.height = height
    }

    /// Asks mpv to call back whenever a frame is due. The callback holds a
    /// reference to this renderer until it is freed.
    func start() {
        mpv_render_context_set_update_callback(render, mpvRenderUpdate,
                                               Unmanaged.passRetained(self).toOpaque())
    }

    /// mpv says a frame is due. Called on mpv's thread; queues one draw on the
    /// main thread unless one is already waiting.
    nonisolated func frameDue() {
        guard !queued.exchange(true, ordering: .acquiringAndReleasing) else { return }
        DispatchQueue.main.async { [self] in
            MainActor.assumeIsolated {
                queued.store(false, ordering: .releasing)
                drawIfDue()
            }
        }
    }

    /// The view changed size or window: draw again at the new size.
    func resize(width: Int32, height: Int32) {
        self.width = width
        self.height = height
        redraw = true
        drawIfDue()
    }

    /// The view is leaving its window: nothing to draw into until it is back.
    func suspend() { suspended = true }

    /// Back in a window: draw again.
    func resume() {
        suspended = false
        redraw = true
        drawIfDue()
    }

    /// Unregisters, frees, and lets go of the reference mpv's callback held —
    /// in that order, and once. Never waits: no other thread draws.
    func stop() {
        guard !freed else { return }
        freed = true
        mpv_render_context_set_update_callback(render, nil, nil)
        mpv_render_context_free(render)
        released.signal()
        Unmanaged.passUnretained(self).release()
    }

    /// Blocks until the render context is freed, up to `timeout`. Called on mpv's
    /// event thread before the handle is destroyed.
    nonisolated func waitUntilFreed(timeout: TimeInterval) -> Bool {
        if released.wait(timeout: .now() + timeout) == .success {
            released.signal()
            return true
        }
        return false
    }

    private func drawIfDue() {
        guard !freed, !suspended, width > 0, height > 0 else { return }
        CGLSetCurrentContext(cgl)
        CGLLockContext(cgl)
        defer { CGLUnlockContext(cgl) }

        let flags = mpv_render_context_update(render)
        guard flags & UInt64(MPV_RENDER_UPDATE_FRAME.rawValue) != 0 || redraw else { return }
        redraw = false

        var fbo = mpv_opengl_fbo(fbo: 0, w: width, h: height, internal_format: 0)
        // mpv's origin is top-left, OpenGL's is bottom-left.
        var flipY: CInt = 1
        withUnsafeMutablePointer(to: &fbo) { fboPointer in
            withUnsafeMutablePointer(to: &flipY) { flipPointer in
                var params = [
                    mpv_render_param(type: MPV_RENDER_PARAM_OPENGL_FBO, data: UnsafeMutableRawPointer(fboPointer)),
                    mpv_render_param(type: MPV_RENDER_PARAM_FLIP_Y, data: UnsafeMutableRawPointer(flipPointer)),
                    mpv_render_param(type: MPV_RENDER_PARAM_INVALID, data: nil),
                ]
                mpv_render_context_render(render, &params)
            }
        }
        CGLFlushDrawable(cgl)
        mpv_render_context_report_swap(render)

        frameCount += 1
        if frameCount == 1 {
            // The first frame, always: the one fact that separates "decoding into
            // a black window" from "playing normally".
            Diagnostics.log("[mpv] first frame drawn")
        } else if frameCount % 300 == 0 {
            Diagnostics.log("[mpv] drew \(frameCount) frames")
        }
    }
}
