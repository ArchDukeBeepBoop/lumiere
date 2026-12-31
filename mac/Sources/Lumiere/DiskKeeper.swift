import AppKit
import IOKit.pwr_mgt
import LumiereKit

/// Keeps the library's disk awake while Lumiere is in use, and wakes it as soon
/// as someone is back at the Mac. See `DiskAwake`.
@MainActor
final class DiskKeeper {
    static let shared = DiskKeeper()

    private weak var app: AppModel?
    private var files: [String] = []
    private var loop: Task<Void, Never>?
    private var rhythm = DiskAwake.Rhythm()
    private var hold: IOPMAssertionID?

    func start(_ app: AppModel) {
        self.app = app
        guard loop == nil else { return }
        NotificationCenter.default.addObserver(
            forName: NSApplication.didBecomeActiveNotification, object: nil, queue: .main
        ) { _ in MainActor.assumeIsolated { DiskKeeper.shared.look() } }
        loop = Task { [weak self] in
            while !Task.isCancelled {
                self?.look()
                try? await Task.sleep(for: DiskAwake.beat)
            }
        }
    }

    private func look() {
        guard let app else { return }
        let wanted = DiskAwake.isWanted(
            enabled: Preference.keepsDiskAwake.value, behind: Preference.keepsDiskAwakeBehind.value,
            isActive: NSApp.isActive, hasWindow: Self.hasWindow, isPlaying: app.isPresentingMedia, idle: Self.idle)
        if !wanted { release() }
        guard rhythm.reads(wanted: wanted, now: Date()) else { return }
        Task { await touch(app) }
    }

    private func touch(_ app: AppModel) async {
        if files.isEmpty { files = (try? await app.repository?.filesOnExternalDisks()) ?? [] }
        guard !files.isEmpty else { return }
        keep()
        let seconds = await DiskAwake.touch(DiskAwake.onePerVolume(files.shuffled()))
        if seconds > 1 { Diagnostics.log(String(format: "[disk] was asleep, awake in %.1fs", seconds)) }
    }

    /// macOS's own hold on its ten-minute timer. It wakes nothing: the read does.
    private func keep() {
        guard hold == nil else { return }
        var id = IOPMAssertionID(0)
        if IOPMAssertionCreateWithName(
            kIOPMAssertPreventDiskIdle as CFString, IOPMAssertionLevel(kIOPMAssertionLevelOn),
            "Lumiere keeps the media disk ready" as CFString, &id) == kIOReturnSuccess { hold = id }
    }

    private func release() {
        guard let id = hold else { return }
        IOPMAssertionRelease(id)
        hold = nil
    }

    /// A window that is open, behind other apps or in the Dock too. The menu bar
    /// icon alone is not using Lumiere.
    private static var hasWindow: Bool {
        NSApp.isHidden || NSApp.windows.contains { $0.canBecomeMain && ($0.isVisible || $0.isMiniaturized) }
    }

    /// Since the last key, click or movement of the pointer, anywhere on the Mac.
    private static var idle: TimeInterval {
        CGEventType(rawValue: ~0).map {
            CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: $0)
        } ?? 0
    }
}
