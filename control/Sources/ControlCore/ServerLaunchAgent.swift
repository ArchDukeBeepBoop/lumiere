import Foundation

/// The server's launchd agent: a plist in `~/Library/LaunchAgents` that names the
/// server by its path, written and loaded by this app.
///
/// It was an `SMAppService` agent until 2026-11-16, and that broke after three
/// installs (2026-11-09, 11-11, 11-16). These builds carry no Apple Team ID, so
/// macOS ties such a job to one build's exact signature: every install left it
/// unlaunchable (status 78) until it was registered again. On 11-16 the
/// re-registration itself went wrong — macOS rebuilt the login item from the
/// plist and, without a Team ID, dropped its link to this app ("Bundle
/// identifiers from launchd plist ignored because the executable doesn't have a
/// Team ID"). Nothing an app can call repairs that, and the server stayed down.
///
/// A plain agent file is what launchd ran before login items existed, and what
/// Homebrew's services still use. launchd starts the program at the path it is
/// given — no signature to go stale, no login-item record to lose — so an
/// install that replaces the binary leaves it working. It is anyone's build's
/// answer, which matters for an app meant to be built from source.
public enum ServerLaunchAgent {
    public static let label = "com.lumiere.lumiered"

    /// The `SMAppService` job's label, retired. Never this agent's: macOS can
    /// still hold the old registration, and two jobs under one label would leave
    /// whichever loaded second unable to load at all.
    public static let retiredLabel = "com.lumiere.server"
    public static let retiredPlistName = "com.lumiere.server.plist"

    public static func plistURL(home: URL) -> URL {
        home.appendingPathComponent("Library/LaunchAgents/\(label).plist")
    }

    /// The agent file for the server at `binary`.
    ///
    /// The same behaviour the `SMAppService` agent had: started at login,
    /// restarted after a crash (a non-zero exit) after ten seconds, and left
    /// stopped after exiting 0 — a SIGTERM from Stop, or a refused library. Its
    /// own log is lumiered.log in the data folder; stdout and stderr go nowhere.
    public static func plist(binary: URL) -> Data {
        let agent: [String: Any] = [
            "Label": label,
            "ProgramArguments": [binary.path],
            "RunAtLoad": true,
            "KeepAlive": ["SuccessfulExit": false],
            "ThrottleInterval": 10,
            "ProcessType": "Standard",
            "LimitLoadToSessionType": "Aqua",
            "StandardOutPath": "/dev/null",
            "StandardErrorPath": "/dev/null",
        ]
        // Only an unserialisable value can fail, and every value above is fixed.
        return (try? PropertyListSerialization.data(fromPropertyList: agent, format: .xml, options: 0)) ?? Data()
    }

    /// Whether the file on disk must be replaced: missing, unreadable, or
    /// different — another copy of the app, or an older version of the file.
    /// Compared as property lists, not bytes, so a file that says the same thing
    /// in another order is left alone, and launchd is not reloaded for nothing.
    public static func needsWriting(existing: Data?, wanted: Data) -> Bool {
        guard let existing,
              let old = try? PropertyListSerialization.propertyList(from: existing, format: nil) as? NSDictionary,
              let new = try? PropertyListSerialization.propertyList(from: wanted, format: nil) as? NSDictionary
        else { return true }
        return !old.isEqual(new)
    }
}
