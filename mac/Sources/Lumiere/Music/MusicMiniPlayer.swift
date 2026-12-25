import AppKit
import SwiftUI
import LumiereKit

/// The music MiniPlayer, as Apple Music has it: Window › Switch to MiniPlayer
/// (⌥⌘M) puts the main window away and leaves a small square of artwork with
/// the controls under the pointer. Expand brings the main window back.
///
/// A real window rather than the bar along the shell's bottom, because the
/// point is to keep the music while the Mac is used for something else — the
/// bar only exists while Lumiere's own window is on screen.
@MainActor
final class MusicMiniPlayer {
    static let shared = MusicMiniPlayer()
    private var window: NSWindow?
    private var hidden: [NSWindow] = []

    var isOpen: Bool { window != nil }

    func toggle(app: AppModel) {
        if isOpen { expand() } else { show(app: app) }
    }

    func show(app: AppModel) {
        guard window == nil, app.music.current != nil,
              let pipeline = app.imagePipeline, let serverURL = app.client?.session.serverURL else { return }
        let view = MusicMiniPlayerView(
            music: app.music, pipeline: pipeline, serverURL: serverURL,
            onExpand: { [weak self] in self?.expand() },
            onEnd: { app.closeMusic() },
            onFloatChange: { [weak self] floats in self?.window?.level = floats ? .floating : .normal },
            onQueueToggle: { [weak self] shows, height in self?.grow(shows ? height : -height) }
        )
        let window = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 300, height: 300),
            styleMask: [.titled, .closable, .resizable, .fullSizeContentView],
            backing: .buffered, defer: false)
        window.titleVisibility = .hidden
        window.titlebarAppearsTransparent = true
        window.isMovableByWindowBackground = true
        window.standardWindowButton(.miniaturizeButton)?.isHidden = true
        window.standardWindowButton(.zoomButton)?.isHidden = true
        window.minSize = NSSize(width: 220, height: 220)
        window.level = Preference.miniPlayerFloats.value ? .floating : .normal
        window.collectionBehavior = [.fullScreenAuxiliary]
        window.isReleasedWhenClosed = false
        window.contentView = NSHostingView(rootView: view)
        // Where Apple Music's opens the first time, and then where it was left.
        window.setFrameAutosaveName("MusicMiniPlayer")
        if window.frame.origin == .zero { window.center() }
        // Square again: a frame saved with Up Next open would reopen tall with
        // nothing under the cover. The top edge stays where it was left.
        var square = window.frame
        square.origin.y += square.height - square.width
        square.size.height = square.width
        window.setFrame(square, display: false)
        NotificationCenter.default.addObserver(
            forName: NSWindow.willCloseNotification, object: window, queue: .main
        ) { _ in MainActor.assumeIsolated { MusicMiniPlayer.shared.closed() } }

        // The main window goes, as in Apple Music: the MiniPlayer replaces it.
        hidden = NSApp.windows.filter { $0.isVisible && $0 !== window && $0.canBecomeMain }
        hidden.forEach { $0.orderOut(nil) }
        window.makeKeyAndOrderFront(nil)
        self.window = window
    }

    /// Taller or shorter by the list's height, keeping the top edge where it
    /// is — the artwork stays put and the list unrolls beneath it.
    private func grow(_ delta: CGFloat) {
        guard let window else { return }
        var frame = window.frame
        frame.size.height += delta
        frame.origin.y -= delta
        window.minSize.height = max(220, window.minSize.height + delta)
        window.setFrame(frame, display: true, animate: true)
    }

    /// Back to the full window.
    func expand() {
        window?.close()
    }

    /// However it closes — Expand, its close button — the main window comes
    /// back. A Mac left with no visible Lumiere window and music playing reads
    /// as a crash.
    private func closed() {
        window = nil
        hidden.forEach { $0.makeKeyAndOrderFront(nil) }
        hidden = []
        NSApp.activate(ignoringOtherApps: true)
    }
}
