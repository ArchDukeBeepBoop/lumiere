import AppKit
import LumiereKit

/// The room's edges outside the window: windows opened after entering, and the
/// Mac sleeping or locking. See `RoomExposure`.
@MainActor
extension AppModel {

    /// Every window that comes on screen or to the front while the room is open
    /// is covered as the first ones were. Notifications only, no polling.
    func watchRoomWindows() {
        let center = NotificationCenter.default
        for name in [NSWindow.didBecomeKeyNotification, NSWindow.didChangeOcclusionStateNotification] {
            center.addObserver(forName: name, object: nil, queue: .main) { note in
                let window = note.object as? NSWindow
                MainActor.assumeIsolated {
                    guard RoomChrome.isCovered, let window else { return }
                    RoomChrome.cover(window)
                }
            }
        }
    }

    /// Sleep, the displays sleeping, or the screen locking close the room and
    /// stop what plays in it — the room is not waiting on the other side of the
    /// lock screen. A Settings toggle, on by default.
    func watchSleepAndLock() {
        let workspace = NSWorkspace.shared.notificationCenter
        for name in [NSWorkspace.willSleepNotification, NSWorkspace.screensDidSleepNotification] {
            workspace.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.closeRoomForLock() }
            }
        }
        DistributedNotificationCenter.default().addObserver(
            forName: Notification.Name("com.apple.screenIsLocked"), object: nil, queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.closeRoomForLock() }
        }
    }

    private func closeRoomForLock() {
        guard RoomExposure.closesOnLock(inRoom: isShowingPrivateLibraries,
                                        preference: Preference.roomClosesOnLock.value) else { return }
        Diagnostics.log("[room] closed: the Mac slept or locked")
        Task { await hideNow() }
    }
}
