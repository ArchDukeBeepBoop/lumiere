import AppKit
import LumiereKit

/// Wakes the library's disk when Lumiere comes forward, and keeps it awake
/// while it is in use. See `DiskAwake`.
@MainActor
final class DiskKeeper {
    static let shared = DiskKeeper()

    private weak var app: AppModel?
    private var files: [String] = []
    private var loop: Task<Void, Never>?
    private var isTouching = false
    private var last = Date.distantPast

    func start(_ app: AppModel) {
        self.app = app
        guard loop == nil else { return }
        NotificationCenter.default.addObserver(
            forName: NSApplication.didBecomeActiveNotification, object: nil, queue: .main
        ) { _ in MainActor.assumeIsolated { DiskKeeper.shared.cameForward() } }
        loop = Task { [weak self] in
            while !Task.isCancelled {
                await self?.touch()
                try? await Task.sleep(for: DiskAwake.interval)
            }
        }
    }

    /// Switching between windows is not worth a read each time.
    private func cameForward() {
        guard Date().timeIntervalSince(last) > 60 else { return }
        Task { await touch() }
    }

    private func touch() async {
        guard !isTouching, let app, DiskAwake.isWanted(
            enabled: Preference.keepsDiskAwake.value, isActive: NSApp.isActive,
            isPlaying: app.isPresentingMedia, idle: Self.idle) else { return }
        isTouching = true
        defer { isTouching = false }
        if files.isEmpty { files = (try? await app.repository?.filesOnExternalDisks()) ?? [] }
        guard !files.isEmpty else { return }
        let seconds = await DiskAwake.touch(DiskAwake.onePerVolume(files.shuffled()))
        last = Date()
        if seconds > 1 { Diagnostics.log(String(format: "[disk] was asleep, awake in %.1fs", seconds)) }
    }

    /// Since the last key, click or movement of the pointer, anywhere on the Mac.
    private static var idle: TimeInterval {
        CGEventType(rawValue: ~0).map {
            CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: $0)
        } ?? 0
    }
}
