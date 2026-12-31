import AppKit
import LocalAuthentication
import LumiereKit

/// The private room: the private libraries as a space of their own.
///
/// "Show Private Libraries" used to add them beside everything else, which
/// mixed those libraries into the same Home, the same Continue Watching and
/// the same search as everything the household watches. Now it is a room you
/// go into. Inside: only those libraries, their own Home, a quieter palette,
/// the window titled plainly and closed to screen capture. Outside: none of it.
///
/// Entering can ask for Touch ID or the Mac's password — the Mac's own lock,
/// never a password of Lumiere's — and the room closes itself when Lumiere has
/// been in the background for the time chosen in Settings.
@MainActor
extension AppModel {

    /// Opens the room, after the Mac's own authentication if that is on.
    func enterRoom() async {
        guard hasPrivateLibraries, !isShowingPrivateLibraries else { return }
        if Preference.roomRequiresUnlock.value, !(await Self.unlock()) { return }
        music.beforeRoom = Set(music.queue.map(\.id))
        RoomIdle.leftAt = nil
        RoomPreferences.enter()
        RoomChrome.apply(inRoom: true)
        RoomHideKey.update(inRoom: true)
        NowPlaying.shared.inRoom = true
        await setShowingPrivateLibraries(true)
        Diagnostics.log("[room] entered")
    }

    /// Leaves the room: back to the main Home, the palette and window as they
    /// were, and nothing of the room left in the back stack or still playing.
    func leaveRoom() async {
        guard isShowingPrivateLibraries else { return }
        // Picture in Picture and the player's window outlive the page they came from.
        if let id = nowPlayingItemId, await repository?.isPrivateTitle(id) != false { closeFilm() }
        stopRoomMusic()
        guard isShowingPrivateLibraries else { return }
        RoomPreferences.leave()
        RoomChrome.apply(inRoom: false)
        RoomHideKey.update(inRoom: false)
        await setShowingPrivateLibraries(false)
        // Last: until the pages have changed, what is on them is still the room's. Not
        // at all if the room was opened again meanwhile.
        if !isShowingPrivateLibraries, !RoomPreferences.isActive {
            RoomChrome.uncover()
            NowPlaying.shared.inRoom = false
            await DockMenu.refresh(self)
        }
        Diagnostics.log("[room] left")
    }

    /// The quick hide: stop whatever is playing and leave, at once.
    func hideNow() async {
        closeFilm()
        await leaveRoom()
    }

    /// Naming the private libraries with the room closed asks for what opening it asks for.
    static func mayShowPrivateNames() async -> Bool {
        guard Preference.roomRequiresUnlock.value else { return true }
        return await unlock(to: "see which libraries are private")
    }

    private static func unlock(to reason: String = "open your private libraries") async -> Bool {
        let context = LAContext()
        var error: NSError?
        // Touch ID where there is a sensor, the login password where there is not.
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else {
            return true
        }
        return (try? await context.evaluatePolicy(
            .deviceOwnerAuthentication, localizedReason: reason
        )) ?? false
    }

    /// Closes the room after Lumiere has been in the background for the chosen
    /// time. Started once at launch.
    func watchRoomIdle() {
        guard !RoomIdle.isWatched else { return }
        RoomIdle.isWatched = true
        watchRoomWindows()
        watchSleepAndLock()
        let center = NotificationCenter.default
        // ⌃⌘H from another app: out of the room, and Lumiere out of sight.
        center.addObserver(forName: .roomHideKeyPressed, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                // Out of sight first: leaving waits for the pages to change.
                NSApp.hide(nil)
                await self?.hideNow()
            }
        }
        center.addObserver(forName: NSApplication.didResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                RoomIdle.leftAt = Date()
                self?.waitBehindOtherApps()
            }
        }
        center.addObserver(forName: NSApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in
                RoomIdle.waiting?.cancel()
                await self?.closeRoomIfIdle()
                RoomIdle.leftAt = nil
            }
        }
    }

    /// Behind another app the room is still on screen, so it closes when its time is up
    /// rather than when Lumiere next comes to the front.
    private func waitBehindOtherApps() {
        RoomIdle.waiting?.cancel()
        let minutes = Preference.roomLockMinutes.value
        guard isShowingPrivateLibraries, minutes >= 0 else { return }
        RoomIdle.waiting = Task { [weak self] in
            // A moment even for At Once: a system prompt takes the front and gives it back.
            var pause = max(1, Double(minutes) * 60)
            while (try? await Task.sleep(for: .seconds(pause))) != nil {
                guard let self, isShowingPrivateLibraries, !(await closeRoomIfIdle()) else { return }
                pause = 30
            }
        }
    }

    @discardableResult
    private func closeRoomIfIdle() async -> Bool {
        guard let left = RoomIdle.leftAt, RoomExposure.closesWhenIdle(
            inRoom: isShowingPrivateLibraries, minutes: Preference.roomLockMinutes.value,
            away: Date().timeIntervalSince(left),
            isPlaying: NowPlaying.shared.isRunning || (music.isPlaying && hasRoomMusic)
        ) else { return false }
        Diagnostics.log("[room] closed: Lumiere was behind other apps")
        await leaveRoom()
        return true
    }
}

@MainActor
enum RoomIdle {
    /// When Lumiere went behind another app, and what waits to close the room.
    static var leftAt: Date?
    static var waiting: Task<Void, Never>?
    /// The watches are the app's, not the session's: signing in again adds none.
    static var isWatched = false
}

/// What changes about the window in the room: its palette, its title, and
/// whether it can be captured.
@MainActor
enum RoomChrome {
    /// Whether the room is open, for titles decided while it is.
    static var isOpen = false
    /// Whether windows are kept out of captures: while the room is open, and on the way
    /// out until its pages are gone.
    private(set) static var isCovered = false
    private static var appearance = BorrowedAppearance<NSAppearance>()

    /// One window, as the room wants it. Also called for every window that
    /// appears while the room is open — a reopened main window, the mini player,
    /// Backups — which the loop in `apply` never saw. See `watchRoomWindows`.
    static func cover(_ window: NSWindow) {
        // Kept out of screenshots, screen sharing and recordings while inside.
        let blocks = RoomExposure.blocksCapture(inRoom: isCovered, preference: Preference.roomBlocksCapture.value)
        let sharing: NSWindow.SharingType = blocks ? .none : .readOnly
        if window.sharingType != sharing { window.sharingType = sharing }
        // The title is what the Dock, Mission Control and the Window menu show.
        if isOpen, window.title != "Lumiere", window.identifier?.rawValue.hasPrefix("main") ?? true {
            window.title = "Lumiere"
        }
    }

    /// The last step of leaving.
    static func uncover() {
        isCovered = false
        for window in NSApp.windows { cover(window) }
    }

    static func apply(inRoom: Bool) {
        isOpen = inRoom
        if inRoom { isCovered = true }
        RoomTheme.isOn = inRoom && Preference.roomUsesOwnTheme.value
        RoomTheme.warm.store(Preference.roomThemeWarm.value, ordering: .relaxed)
        for window in NSApp.windows where window.isVisible { cover(window) }
        // The palette is resolved when drawn; a nudge to the appearance makes
        // every view draw again with the room's colours, or without them. The room is
        // dark, whatever the Mac is, so the sidebar's system-drawn labels are light on
        // its dark ground.
        let worn = appearance.next(current: NSApp.appearance, room: NSAppearance(named: .darkAqua), inRoom: RoomTheme.isOn)
        for nudge in [NSAppearance.Name.aqua, .darkAqua] { NSApp.appearance = NSAppearance(named: nudge) }
        NSApp.appearance = worn
    }
}
