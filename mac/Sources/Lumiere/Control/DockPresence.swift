import AppKit
import ControlCore

/// Whether Lumiere shows in the Dock, and how it opens.
///
/// The server's menu icon was LumiereControl's until 2026-11-23, when the two
/// apps became one. The icon is what keeps the app — and the watchdog over the
/// server — alive with no window, so closing the last window never quits it;
/// and the Dock icon is the user's choice, "Hide from Dock" in that menu.
enum DockPresence {
    static let key = MenuBarPresence.showInDockKey

    static func policy(showInDock: Bool) -> NSApplication.ActivationPolicy {
        showInDock ? .regular : .accessory
    }

    static func opensWindowless(arguments: [String], launchedAsLoginItem: Bool) -> Bool {
        MenuBarPresence.opensWindowless(arguments: arguments, launchedAsLoginItem: launchedAsLoginItem)
    }

    static let quitsWithLastWindow = MenuBarPresence.quitsWithLastWindow

    static var showInDock: Bool {
        UserDefaults.standard.object(forKey: key) as? Bool ?? MenuBarPresence.showsInDockByDefault
    }

    @MainActor static func apply(showInDock: Bool) {
        NSApp.setActivationPolicy(policy(showInDock: showInDock))
        // Turning the Dock icon off sends the app behind everything; keep the
        // window someone is looking at in front.
        if !showInDock { NSApp.activate(ignoringOtherApps: true) }
    }

    /// Whether macOS opened this app as a login item.
    @MainActor static var launchedAsLoginItem: Bool {
        guard let event = NSAppleEventManager.shared().currentAppleEvent else { return false }
        return event.eventID == kAEOpenApplication
            && event.paramDescriptor(forKeyword: keyAEPropData)?.enumCodeValue == keyAELaunchedAsLogInItem
    }
}
