import Foundation
import AppKit
import OpenGL.GL3
import CMPV
import LumiereKit

/// The surface mpv renders into, via libmpv's OpenGL render API.
///
/// This is the only embedding path libmpv supports on macOS. Handing mpv an
/// `NSView` through `wid` looks simpler and appears to work — mpv initialises,
/// accepts the file, emits `start-file` — and then never produces a frame,
/// because its Cocoa windowing code is not usable from libmpv. This build has no
/// Cocoa GPU context at all (`--gpu-context` offers only Vulkan), so the render
/// API with a host-provided GL context is the path that actually renders.
public final class MPVVideoView: NSOpenGLView {

    // Not private: the context lifecycle lives in MPVVideoView+Context.swift to
    // keep this file under the line limit, and Swift scopes `private` to the file.

    /// Draws the frames, off the main thread. See `MPVRenderer`.
    // Not private: created and stopped with the render context in
    // MPVVideoView+Context.swift.
    var renderer: MPVRenderer?

    /// Frames drawn so far — the proof the decode path is really rendering,
    /// since mpv can play with no picture at all. See MPVVideoView+Blank.swift.
    var drawCount: Int { renderer?.frameCount ?? 0 }

    /// Fires once the view is in a window and its GL context is usable.
    public var onReady: (() -> Void)?
    public private(set) var isReady = false

    /// 4.1 Core first, 3.2 Core only if the machine cannot give it.
    ///
    /// Asking for the profile we want rather than the minimum we can tolerate,
    /// and nothing more is claimed for it than that. It was added while chasing a
    /// missing HEVC picture, on the theory that 3.2 Core withholds the 16-bit
    /// texture formats a 10-bit plane needs — and that theory was wrong: on this
    /// hardware a 3.2 Core request already yields a GL 4.1 context, R16 and RG16
    /// textures create cleanly under both, and a 10-bit P010 IOSurface binds
    /// through `CGLTexImageIOSurface2D` exactly as an 8-bit NV12 one does. The
    /// real cause was a container question in the planner, not a texture one
    /// here; see `PlaybackDecision.avSupportsVideo`.
    ///
    /// The fallback is real rather than defensive tidiness: `NSOpenGLPixelFormat`
    /// returns nil when it cannot satisfy the attributes, and a Mac too old for
    /// 4.1 should still play video rather than fail to construct a view.
    private static func pixelFormat() -> (NSOpenGLPixelFormat, String)? {
        let profiles: [(UInt32, String)] = [
            (UInt32(NSOpenGLProfileVersion4_1Core), "4.1 Core"),
            (UInt32(NSOpenGLProfileVersion3_2Core), "3.2 Core"),
        ]
        for (profile, name) in profiles {
            let attributes: [NSOpenGLPixelFormatAttribute] = [
                UInt32(NSOpenGLPFAAccelerated),
                UInt32(NSOpenGLPFADoubleBuffer),
                UInt32(NSOpenGLPFAOpenGLProfile), profile,
                UInt32(NSOpenGLPFAColorSize), 24,
                UInt32(NSOpenGLPFAAlphaSize), 8,
                UInt32(NSOpenGLPFADepthSize), 0,
                0,
            ]
            if let format = NSOpenGLPixelFormat(attributes: attributes) {
                return (format, name)
            }
        }
        return nil
    }

    public init() {
        // A nil pixel format would mean no accelerated GL context of any profile,
        // which is not a state this app can render in. Named rather than left to
        // the force-unwrap that used to be here, which would have crashed with
        // nothing said about why.
        guard let (format, profileName) = Self.pixelFormat() else {
            fatalError("No accelerated OpenGL pixel format is available on this Mac.")
        }
        Diagnostics.log("[mpv] OpenGL profile: \(profileName)")
        super.init(frame: .zero, pixelFormat: format)!

        wantsBestResolutionOpenGLSurface = true
        // Video is opaque; blending it would only cost fill rate.
        openGLContext?.setValues([1], for: .swapInterval)
    }

    public required init?(coder: NSCoder) { fatalError("not used") }

    // No deinit teardown: `MPVEngine.stop()` calls `destroyRenderContext()`
    // explicitly, and it must happen before the mpv handle is destroyed anyway.
    // Freeing from a nonisolated deinit would also race the render callback.

    /// Leaving the window — the player closing, or moving to Picture in
    /// Picture: drawing stops while the surface is still valid. A frame swapped
    /// into a surface being torn down is what blocked the render thread.
    public override func viewWillMove(toWindow newWindow: NSWindow?) {
        if newWindow == nil { renderer?.suspend() }
        super.viewWillMove(toWindow: newWindow)
    }

    public override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if window != nil { renderer?.resume() }
        guard window != nil, !isReady else { return }
        isReady = true
        onReady?()
        onReady = nil
    }

    /// Reads a GL string, or a placeholder rather than crashing on a null.
    // Not private: the blank-picture report reads the same string.
    static func glString(_ name: GLenum) -> String {
        guard let raw = glGetString(name) else { return "?" }
        return String(cString: raw)
    }

    // MARK: - Render context

    // MARK: - Drawing

    // Drawing happens on the renderer's thread. The main thread only tells it
    // the size, and holds the context's lock whenever AppKit touches the context.

    /// The drawable in backing pixels, not points: on Retina these differ by 2x,
    /// and getting it wrong renders a quarter of the frame.
    func pixelSize() -> (Int32, Int32) {
        let scale = window?.backingScaleFactor ?? 2
        return (Int32(bounds.width * scale), Int32(bounds.height * scale))
    }

    public override func draw(_ dirtyRect: NSRect) {
        let (w, h) = pixelSize()
        renderer?.resize(width: w, height: h)
    }

    public override func reshape() {
        lockedContext { super.reshape() }
        let (w, h) = pixelSize()
        renderer?.resize(width: w, height: h)
    }

    /// AppKit updating the context — a resize, a move to another window, such as
    /// Picture in Picture's — while the render thread may be drawing with it.
    public override func update() {
        lockedContext { super.update() }
    }

    private func lockedContext(_ body: () -> Void) {
        guard let cgl = openGLContext?.cglContextObj else { body(); return }
        CGLLockContext(cgl)
        defer { CGLUnlockContext(cgl) }
        body()
    }

    /// Resolves GL entry points for mpv. `dlsym` on the OpenGL framework bundle
    /// is the documented way; the symbols are not linkable directly.
    static func glProcAddress(_ name: String) -> UnsafeMutableRawPointer? {
        guard let bundle = CFBundleGetBundleWithIdentifier("com.apple.opengl" as CFString) else {
            return nil
        }
        return CFBundleGetFunctionPointerForName(bundle, name as CFString)
    }
}
