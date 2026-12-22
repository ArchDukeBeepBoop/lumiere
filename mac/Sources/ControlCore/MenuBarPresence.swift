import Foundation

/// The rules for Lumiere living in the menu bar, apart from AppKit so they can
/// be tested. Applied by `DockPresence` in the app.
///
/// Since 2026-11-23 Lumiere carries the server's menu icon, LumiereControl's
/// until then. The icon keeps the app — and the watchdog over the server —
/// running with no window open, and the Dock icon is the user's choice.
public enum MenuBarPresence {
    /// Shared across rooms: it is about this Mac, not about a library.
    public static let showInDockKey = "showInDock"
    /// On unless turned off: an app with no Dock icon surprises a new user.
    public static let showsInDockByDefault = true

    /// Closing the last window leaves the menu icon; it never quits the app.
    public static let quitsWithLastWindow = false

    /// A login launch and `--background` open to the menu bar only: the server
    /// is what has to be up at login, and a window is an imposition.
    public static func opensWindowless(arguments: [String], launchedAsLoginItem: Bool) -> Bool {
        launchedAsLoginItem || arguments.contains("--background")
    }
}

/// LumiereControl's settings, carried into Lumiere once.
///
/// The backup mirror and the cache folder lived in `com.lumiere.control`'s
/// defaults, and the server's settings file is written from them: read empty
/// after the merge, they would have been written out empty, and the nightly
/// backup would have stopped copying to the mirror without a word.
public enum ControlSettingsMigration {
    public static let oldDomain = "com.lumiere.control"
    public static let keys = ["backupMirrorPath", "cachePath", "notifyWhenServerStops", "hasOfferedLoginItem"]

    /// Each old value not already set here. A value set here wins.
    public static func carried(old: [String: Any], current: [String: Any]) -> [String: Any] {
        var out: [String: Any] = [:]
        for key in keys where current[key] == nil {
            if let value = old[key] { out[key] = value }
        }
        return out
    }

    public static func run(into defaults: UserDefaults = .standard) {
        guard let old = UserDefaults(suiteName: oldDomain)?.dictionaryRepresentation() else { return }
        let current = defaults.dictionaryRepresentation()
        for (key, value) in carried(old: old, current: current) { defaults.set(value, forKey: key) }
    }
}
