import AppKit
import AVFoundation
import SwiftUI
import LumiereKit

/// Picture in Picture, held to the browsers' standard.
///
/// What Safari, Chrome and Arc all do, and what this does: the picture in its
/// own floating window, above every other window, on every Space and over
/// full-screen apps; it keeps the video's shape as it is resized; it is dragged
/// by any part of the picture and snaps to the nearest corner when let go; it
/// reopens where it was left; it never takes focus from what you are doing; and
/// controls appear only under the pointer. Meanwhile the main window is yours —
/// the player steps aside, so the library is browsable behind the picture.
///
/// One window for both engines. mpv's view is moved into the window and back
/// (an NSView has one parent, so it leaves the player when it arrives here);
/// AVPlayer gets a second layer on the same player, which AVFoundation allows.
/// It replaces AVKit's own Picture in Picture, which covered only the few files
/// AVPlayer plays, and the old Mini Player, which shrank the whole window.
@MainActor
@Observable
final class PictureInPicture {
    static let shared = PictureInPicture()

    /// Whether the picture is in its own window now. The player watches this
    /// to step aside.
    private(set) var isActive = false
    /// What the floating controls drive.
    private(set) var model: PlayerModel?
    /// Back to the player: the window closes and the picture returns.
    var onReturn: (() -> Void)?
    /// The pointer is over the window, so the controls show. Tracked by
    /// `PiPDragView`, which lies under the controls across the whole picture.
    var isHovering = false

    private var panel: PiPPanel?
    private var videoHost: NSView?
    private static let frameKey = "pictureInPictureFrame"

    /// Opens the window with the player's current picture.
    func start(model: PlayerModel) {
        guard !isActive, let video = videoView(for: model) else { return }
        self.model = model
        let screen = NSScreen.main?.visibleFrame ?? .zero
        let aspect = PiPGeometry.aspect(fromResolution: model.statistics.resolution)
        let frame = PiPGeometry.opening(last: Self.savedFrame, aspect: aspect, in: screen)

        let panel = PiPPanel(frame: frame, aspect: aspect)
        let container = NSView(frame: NSRect(origin: .zero, size: frame.size))
        container.wantsLayer = true
        container.layer?.backgroundColor = NSColor.black.cgColor
        container.layer?.cornerRadius = Theme.Radius.playerGlass
        container.layer?.masksToBounds = true
        video.frame = container.bounds
        video.autoresizingMask = [.width, .height]
        container.addSubview(video)
        // The handle: a native window drag, which the window server runs, not a
        // gesture that moves the window from here a step at a time — that was the
        // lag. Under the controls, so their buttons still take their clicks.
        let handle = PiPDragView(frame: container.bounds)
        handle.autoresizingMask = [.width, .height]
        handle.onDoubleClick = { [weak self] in self?.returnToPlayer() }
        handle.onHover = { [weak self] inside in self?.isHovering = inside }
        container.addSubview(handle)
        let controls = NSHostingView(rootView: PiPControls(pip: self))
        controls.frame = container.bounds
        controls.autoresizingMask = [.width, .height]
        container.addSubview(controls)
        panel.contentView = container
        panel.onSettled = { [weak self] in self?.settle() }
        // Before it is seen: it never comes to the front, which is what the room watches for.
        RoomChrome.cover(panel)
        panel.orderFrontRegardless()

        self.panel = panel
        self.videoHost = video
        isActive = true
    }

    /// The episode changed under the picture — mpv builds a new view per
    /// engine, and the old one is no longer drawn into.
    func replaceVideo(for model: PlayerModel) {
        guard isActive, let container = panel?.contentView,
              let video = videoView(for: model) else { return }
        videoHost?.removeFromSuperview()
        video.frame = container.bounds
        video.autoresizingMask = [.width, .height]
        // Bottom of the stack: under the drag handle and the controls.
        container.addSubview(video, positioned: .below, relativeTo: container.subviews.first)
        videoHost = video
        self.model = model
    }

    /// Closes the window. The player puts mpv's view back by drawing it again.
    func stop() {
        guard isActive else { return }
        if let panel { Self.savedFrame = panel.frame }
        videoHost?.removeFromSuperview()
        panel?.orderOut(nil)
        panel = nil
        videoHost = nil
        model = nil
        isHovering = false
        isActive = false
    }

    /// The window's close button: pause, as the browsers do, and return.
    func close() {
        if let model, model.isPlaying { Task { await model.togglePlayPause() } }
        returnToPlayer()
    }

    func returnToPlayer() {
        stop()
        onReturn?()
    }

    private func settle() {
        guard let panel, let screen = panel.screen?.visibleFrame else { return }
        let snapped = PiPGeometry.snapped(panel.frame, in: screen)
        // Settled already: moving it again would only announce another move.
        guard snapped.integral != panel.frame.integral else { return }
        panel.setFrame(snapped, display: true, animate: true)
        Self.savedFrame = snapped
    }

    private func videoView(for model: PlayerModel) -> NSView? {
        if let engine = model.mpvEngine { return engine.view }
        if let engine = model.avEngine {
            let view = PlayerLayerView()
            view.playerLayer.player = engine.player
            view.playerLayer.videoGravity = .resizeAspect
            return view
        }
        return nil
    }

    /// A per-viewer convenience, so plain defaults: where the window was left.
    private static var savedFrame: CGRect? {
        get { UserDefaults.standard.string(forKey: frameKey).map(NSRectFromString) }
        set { UserDefaults.standard.set(newValue.map(NSStringFromRect), forKey: frameKey) }
    }
}

/// The floating window itself.
final class PiPPanel: NSPanel {
    /// Called when a drag or resize has finished, to snap to a corner.
    var onSettled: (() -> Void)?
    private var settleWork: DispatchWorkItem?

    init(frame: NSRect, aspect: CGFloat) {
        super.init(contentRect: frame,
                   styleMask: [.nonactivatingPanel, .resizable, .fullSizeContentView, .borderless],
                   backing: .buffered, defer: false)
        level = .floating
        collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary]
        isFloatingPanel = true
        hidesOnDeactivate = false
        becomesKeyOnlyIfNeeded = true
        isMovableByWindowBackground = true
        backgroundColor = .clear
        isOpaque = false
        hasShadow = true
        contentAspectRatio = NSSize(width: aspect, height: 1)
        minSize = NSSize(width: PiPGeometry.minWidth, height: PiPGeometry.minWidth / aspect)
        isReleasedWhenClosed = false
        NotificationCenter.default.addObserver(self, selector: #selector(changed),
                                               name: NSWindow.didMoveNotification, object: self)
        NotificationCenter.default.addObserver(self, selector: #selector(changed),
                                               name: NSWindow.didEndLiveResizeNotification, object: self)
    }

    override var canBecomeKey: Bool { true }

    /// Moves arrive continuously while dragging; the snap waits until they stop
    /// and the mouse is up, so the window is never pulled out from under a drag.
    @objc private func changed() {
        settleWork?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard NSEvent.pressedMouseButtons == 0 else { self?.changed(); return }
            self?.onSettled?()
        }
        settleWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.25, execute: work)
    }
}

/// The whole picture as a drag handle, and the hover that shows the controls.
final class PiPDragView: NSView {
    var onDoubleClick: (() -> Void)?
    var onHover: ((Bool) -> Void)?

    override func mouseDown(with event: NSEvent) {
        if event.clickCount == 2 { onDoubleClick?(); return }
        window?.performDrag(with: event)
    }

    override func updateTrackingAreas() {
        super.updateTrackingAreas()
        trackingAreas.forEach(removeTrackingArea)
        addTrackingArea(NSTrackingArea(rect: bounds,
                                       options: [.mouseEnteredAndExited, .activeAlways, .inVisibleRect],
                                       owner: self))
    }

    override func mouseEntered(with event: NSEvent) { onHover?(true) }
    override func mouseExited(with event: NSEvent) { onHover?(false) }
    override var acceptsFirstResponder: Bool { false }
    override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
}
