import AppKit

/// What the engine needs from whatever mpv's picture is drawn in: the
/// main-thread `MPVVideoView` or the off-main `MPVLayerView`. See `MPVHostView`.
@MainActor
protocol MPVDrawingSurface: NSView {
    func createRenderContext(mpv: OpaquePointer) throws
    func destroyRenderContext()
    /// A renderer the event thread must see freed before destroying the handle;
    /// nil when the surface frees its own before returning.
    var closingRenderer: MPVRenderer? { get }
    func reportIfBlank(format: String)
}

extension MPVVideoView: MPVDrawingSurface {
    var closingRenderer: MPVRenderer? { renderer }
}
