import Foundation
import AppKit
import OpenGL.GL3
import QuartzCore
import Synchronization
import CMPV
import LumiereKit

/// mpv's picture drawn by Core Animation on a queue of its own, off the main
/// thread — the way IINA draws, and what CLAUDE.md named as the way off it.
///
/// The main-thread renderer (`MPVRenderer`) had to stay on the main thread
/// because an `NSOpenGLView`'s context is locked by AppKit whenever the view's
/// geometry changes, and a render thread holding that lock across a swap froze
/// resizing and closing. A `CAOpenGLLayer` owns its context: AppKit never locks
/// it, so drawing can live on `MPVVideoLayer.queue`. Measured standalone before
/// it was built in (2026-12-04): 4K HDR10 at 24 fps with every frame drawn off
/// the main thread, VideoToolbox zero-copy (this context takes the surfaces the
/// NSOpenGLView would not), resizing and Picture in Picture working, closing in
/// 0.3 s, and no window of mpv's own.
final class MPVVideoLayer: CAOpenGLLayer {
    static let queue = DispatchQueue(label: "com.lumiere.mpv-draw", qos: .userInteractive)

    /// Everything the drawing queue and mpv's thread share with the layer:
    /// atomics only, so it crosses threads as a proven Sendable rather than
    /// the layer being declared one.
    final class Shared: Sendable {
        let render = Atomic<Int>(0)
        let context = Atomic<Int>(0)
        let frames = Atomic<Int>(0)
        let queued = Atomic<Bool>(false)
    }
    let shared = Shared()
    
    var frameCount: Int { shared.frames.load(ordering: .relaxed) }
    var hasContext: Bool { shared.context.load(ordering: .acquiring) != 0 }

    override init() {
        super.init()
        isAsynchronous = false
        needsDisplayOnBoundsChange = true
        backgroundColor = NSColor.black.cgColor
    }
    override init(layer: Any) { super.init(layer: layer) }
    required init?(coder: NSCoder) { fatalError("not used") }

    override func copyCGLPixelFormat(forDisplayMask mask: UInt32) -> CGLPixelFormatObj {
        let attributes: [CGLPixelFormatAttribute] = [
            kCGLPFAOpenGLProfile, CGLPixelFormatAttribute(UInt32(kCGLOGLPVersion_3_2_Core.rawValue)),
            kCGLPFADoubleBuffer, kCGLPFAAccelerated, kCGLPFAAllowOfflineRenderers,
            CGLPixelFormatAttribute(0),
        ]
        var format: CGLPixelFormatObj?
        var count: GLint = 0
        CGLChoosePixelFormat(attributes, &format, &count)
        return format ?? super.copyCGLPixelFormat(forDisplayMask: mask)
    }

    override func copyCGLContext(forPixelFormat format: CGLPixelFormatObj) -> CGLContextObj {
        let context = super.copyCGLContext(forPixelFormat: format)
        shared.context.store(Int(bitPattern: UnsafeMutableRawPointer(context)), ordering: .releasing)
        return context
    }

    override func canDraw(inCGLContext ctx: CGLContextObj, pixelFormat pf: CGLPixelFormatObj,
                          forLayerTime t: CFTimeInterval, displayTime ts: UnsafePointer<CVTimeStamp>?) -> Bool {
        shared.render.load(ordering: .acquiring) != 0
    }

    override func draw(inCGLContext ctx: CGLContextObj, pixelFormat pf: CGLPixelFormatObj,
                       forLayerTime t: CFTimeInterval, displayTime ts: UnsafePointer<CVTimeStamp>?) {
        CGLLockContext(ctx)
        defer { CGLUnlockContext(ctx) }
        guard let render = OpaquePointer(bitPattern: shared.render.load(ordering: .acquiring)) else { return }
        var framebuffer: GLint = 0
        glGetIntegerv(GLenum(GL_DRAW_FRAMEBUFFER_BINDING), &framebuffer)
        var viewport = [GLint](repeating: 0, count: 4)
        glGetIntegerv(GLenum(GL_VIEWPORT), &viewport)
        var fbo = mpv_opengl_fbo(fbo: Int32(framebuffer), w: viewport[2], h: viewport[3], internal_format: 0)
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
        glFlush()
        mpv_render_context_report_swap(render)
        let drawn = shared.frames.add(1, ordering: .relaxed).newValue
        if drawn == 1 {
            Diagnostics.log("[mpv] first frame drawn (off the main thread: \(!Thread.isMainThread))")
        } else if drawn % 300 == 0 {
            Diagnostics.log("[mpv] drew \(drawn) frames")
        }
        super.draw(inCGLContext: ctx, pixelFormat: pf, forLayerTime: t, displayTime: ts)
    }

    /// Drawn from `queue`, so the transaction is flushed here rather than
    /// waiting for the main thread's run loop to commit it.
    override func display() {
        super.display()
        CATransaction.flush()
    }

    /// mpv's "a frame is ready", from mpv's own thread: one draw queued at a time.
    /// The layer is reached by address on the queue: it is retained from
    /// `attach` until `detach` has drained the queue, so it outlives any draw.
    func frameDue() {
        let shared = self.shared
        guard !shared.queued.exchange(true, ordering: .acquiringAndReleasing) else { return }
        let address = Int(bitPattern: Unmanaged.passUnretained(self).toOpaque())
        Self.queue.async {
            shared.queued.store(false, ordering: .releasing)
            guard let render = OpaquePointer(bitPattern: shared.render.load(ordering: .acquiring)),
                  let pointer = UnsafeRawPointer(bitPattern: address) else { return }
            if mpv_render_context_update(render) & UInt64(MPV_RENDER_UPDATE_FRAME.rawValue) != 0 {
                Unmanaged<MPVVideoLayer>.fromOpaque(pointer).takeUnretainedValue().display()
            }
        }
    }

    /// Creates mpv's render context against this layer's own GL context, on
    /// the drawing queue.
    func attach(mpv: OpaquePointer) throws {
        let box = MPVHandleBox(raw: mpv)
        let shared = self.shared
        let created: Int = Self.queue.sync {
            guard let context = CGLContextObj(bitPattern: shared.context.load(ordering: .acquiring)) else { return 0 }
            CGLSetCurrentContext(context)
            CGLLockContext(context)
            defer { CGLUnlockContext(context) }
            var initParams = mpv_opengl_init_params(
                get_proc_address: { _, name in
                    guard let name, let bundle = CFBundleGetBundleWithIdentifier("com.apple.opengl" as CFString) else { return nil }
                    return CFBundleGetFunctionPointerForName(bundle, String(cString: name) as CFString)
                },
                get_proc_address_ctx: nil
            )
            let apiType = strdup(MPV_RENDER_API_TYPE_OPENGL)
            defer { free(apiType) }
            var render: OpaquePointer?
            let status = withUnsafeMutablePointer(to: &initParams) { initPointer in
                var params = [
                    mpv_render_param(type: MPV_RENDER_PARAM_API_TYPE, data: UnsafeMutableRawPointer(apiType)),
                    mpv_render_param(type: MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, data: UnsafeMutableRawPointer(initPointer)),
                    mpv_render_param(type: MPV_RENDER_PARAM_INVALID, data: nil),
                ]
                return mpv_render_context_create(&render, box.raw, &params)
            }
            guard status >= 0, let render else { return Int(status) }
            return Int(bitPattern: UnsafeMutableRawPointer(render))
        }
        guard created > 0 else {
            throw PlayerEngineError.engineUnavailable(created == 0
                ? "The video layer has no GL context yet."
                : "mpv render context: error \(created)")
        }
        shared.render.store(created, ordering: .releasing)
        let render = OpaquePointer(bitPattern: created)
        mpv_render_context_set_update_callback(render, { context in
            guard let context else { return }
            Unmanaged<MPVVideoLayer>.fromOpaque(context).takeUnretainedValue().frameDue()
        }, Unmanaged.passRetained(self).toOpaque())
        Diagnostics.log("[mpv] drawing off the main thread")
    }

    /// Frees the render context. Waits for at most the frame being drawn —
    /// drawing never waits on the main thread, so this cannot deadlock.
    func detach() {
        let shared = self.shared
        let address = shared.render.exchange(0, ordering: .acquiringAndReleasing)
        guard let render = OpaquePointer(bitPattern: address) else { return }
        mpv_render_context_set_update_callback(render, nil, nil)
        let contextAt = shared.context.load(ordering: .acquiring)
        let box = MPVHandleBox(raw: render)
        Self.queue.sync {
            if let context = CGLContextObj(bitPattern: contextAt) {
                CGLSetCurrentContext(context)
                CGLLockContext(context)
                mpv_render_context_free(box.raw)
                CGLUnlockContext(context)
            } else {
                mpv_render_context_free(box.raw)
            }
        }
        Unmanaged.passUnretained(self).release()
    }
}

/// The view that hosts `MPVVideoLayer`.
@MainActor
public final class MPVLayerView: NSView, MPVDrawingSurface {
    let videoLayer = MPVVideoLayer()

    public init() {
        super.init(frame: .zero)
        layer = videoLayer
        wantsLayer = true
        layerContentsRedrawPolicy = .duringViewResize
    }
    public required init?(coder: NSCoder) { fatalError("not used") }

    func createRenderContext(mpv: OpaquePointer) throws {
        // Core Animation makes the layer's GL context on its first display.
        if !videoLayer.hasContext { videoLayer.display() }
        try videoLayer.attach(mpv: mpv)
    }
    func destroyRenderContext() { videoLayer.detach() }
    var closingRenderer: MPVRenderer? { nil }
    func reportIfBlank(format: String) {
        guard videoLayer.frameCount == 0 else { return }
        Diagnostics.log("[mpv] NO PICTURE: playing but no frame has been drawn (layer). video=\(format)")
    }
}
