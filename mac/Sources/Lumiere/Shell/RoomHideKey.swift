import AppKit
import Carbon.HIToolbox
import LumiereKit

extension Notification.Name {
    /// ⌃⌘H pressed in any app while the room is open. See `RoomHideKey`.
    static let roomHideKeyPressed = Notification.Name("lumiere.roomHideKeyPressed")
}

/// ⌃⌘H from any app while the private room is open: leave it and hide Lumiere.
///
/// Hide Now was a menu item, so it only worked with Lumiere in front — no use
/// when someone walks in while another app is. A Carbon hot key is system-wide
/// and needs no Accessibility permission. Held only while the room is open
/// (`RoomLook.holdsGlobalHideKey`), so the shortcut is never taken from other
/// apps the rest of the time.
@MainActor
enum RoomHideKey {
    private static var hotKey: EventHotKeyRef?
    private static var handlerInstalled = false

    static func update(inRoom: Bool) {
        let wanted = RoomLook.holdsGlobalHideKey(inRoom: inRoom, enabled: Preference.roomGlobalHideKey.value)
        if wanted, hotKey == nil { register() }
        if !wanted, let key = hotKey { UnregisterEventHotKey(key); hotKey = nil }
    }

    private static func register() {
        if !handlerInstalled {
            var spec = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
            let status = InstallEventHandler(GetApplicationEventTarget(), roomHideKeyHandler, 1, &spec, nil, nil)
            handlerInstalled = status == noErr
            if !handlerInstalled { Diagnostics.log("[room] hide key handler failed: \(status)"); return }
        }
        let id = EventHotKeyID(signature: OSType(0x4C4D5248), id: 1)  // "LMRH"
        var ref: EventHotKeyRef?
        let status = RegisterEventHotKey(UInt32(kVK_ANSI_H), UInt32(cmdKey | controlKey), id,
                                         GetApplicationEventTarget(), 0, &ref)
        // Another app may hold ⌃⌘H already. The menu item still works in Lumiere,
        // so this is logged rather than shown: nothing the user did failed.
        if status == noErr { hotKey = ref } else { Diagnostics.log("[room] ⌃⌘H is taken: \(status)") }
    }
}

/// Carbon calls this on the main thread, but as a C function: written outside
/// any actor (see CLAUDE.md on framework callbacks) and handing off by notification.
private func roomHideKeyHandler(_ call: EventHandlerCallRef?, _ event: EventRef?, _ data: UnsafeMutableRawPointer?) -> OSStatus {
    DispatchQueue.main.async { NotificationCenter.default.post(name: .roomHideKeyPressed, object: nil) }
    return noErr
}
