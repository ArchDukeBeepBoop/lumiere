import Foundation
import AppKit
import LumiereKit

/// The view the player puts on screen, whichever way mpv draws.
///
/// Metal (off, see `Preference.metalVideo`: this mpv opens its own window
/// instead of drawing here): mpv is handed this view by `wid` and
/// draws into it itself, through its Vulkan-on-Metal backend (`macvk`), on its
/// own thread. That is what finally gives this Mac zero-copy hardware decoding —
/// VideoToolbox's surfaces go straight to the GPU — and takes drawing off the
/// main thread, which the OpenGL path had to keep (see `MPVRenderer`).
/// Measured with a standalone libmpv before it was built in: H.264 and 4K HDR10
/// HEVC decoded by `videotoolbox`, steady 24 fps, moving the view to another
/// window (Picture in Picture) kept playing, and closing took 15 ms.
///
/// OpenGL (Settings › Playback): the earlier `MPVVideoView` inside this one, as
/// it was, for a Mac or a build where Metal misbehaves.
@MainActor
public final class MPVHostView: NSView {
    /// Where the picture is drawn through OpenGL: off the main thread
    /// (`MPVLayerView`, the default) or on it (`MPVVideoView`); nil under Metal.
    let surface: (any MPVDrawingSurface)?
    public var usesMetal: Bool { surface == nil }

    public var onReady: (() -> Void)?
    public private(set) var isReady = false

    public init(metal: Bool, offMain: Bool) {
        if metal {
            surface = nil
        } else if offMain {
            surface = MPVLayerView()
        } else {
            surface = MPVVideoView()
        }
        super.init(frame: .zero)
        wantsLayer = true
        if let surface {
            surface.frame = bounds
            surface.autoresizingMask = [.width, .height]
            addSubview(surface)
        }
        Diagnostics.log("[mpv] drawing with \(metal ? "Metal" : offMain ? "OpenGL, off the main thread" : "OpenGL, on the main thread")")
    }

    public required init?(coder: NSCoder) { fatalError("not used") }

    /// The address mpv's `wid` option takes.
    var windowID: String { String(Int(bitPattern: Unmanaged.passUnretained(self).toOpaque())) }

    public override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        guard window != nil, !isReady else { return }
        isReady = true
        onReady?()
        onReady = nil
    }
}
