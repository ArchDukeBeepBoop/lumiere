import Foundation

/// The files this app and the server leave for each other in
/// `~/Library/Preferences`, beside the server's witness.
///
/// Under launchd the server's arguments are fixed in its job, so what the
/// person chooses in Settings cannot be passed as flags. It is written here
/// instead, and the server reads it at start (LumiereServer
/// `config.applyPreferences`). Start Fresh is a marker the server honours once
/// and removes; a refused start is a file the server writes, because its exit
/// status is launchd's to see, not this app's.
public enum ServerFiles {

    public static let preferences = FileManager.default.homeDirectoryForCurrentUser
        .appendingPathComponent("Library/Preferences")

    static let settingsName = "com.lumiere.server.json"
    static let freshName = "com.lumiere.server.start-fresh"
    static let refusalName = "com.lumiere.server.refused.json"

    /// What Settings chose. Empty or nil leaves the server's own default.
    public static func writeSettings(backupMirror: String?, cache: String?,
                                     in dir: URL = preferences) throws {
        var settings: [String: String] = [:]
        if let backupMirror, !backupMirror.isEmpty { settings["backupMirror"] = backupMirror }
        if let cache, !cache.isEmpty { settings["cache"] = cache }
        let data = try JSONSerialization.data(withJSONObject: settings, options: [.sortedKeys, .withoutEscapingSlashes])
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try data.write(to: dir.appendingPathComponent(settingsName), options: .atomic)
    }

    /// Asks the next start to begin with an empty library.
    public static func requestFreshStart(in dir: URL = preferences) throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try Data().write(to: dir.appendingPathComponent(freshName))
    }

    /// Why the server last refused to start, if it is refusing now.
    public static func refusal(in dir: URL = preferences) -> String? {
        guard let data = try? Data(contentsOf: dir.appendingPathComponent(refusalName)),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let reason = object["reason"] as? String, !reason.isEmpty else { return nil }
        return reason
    }
}
