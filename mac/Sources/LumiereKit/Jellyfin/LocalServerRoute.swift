import Foundation

/// Which address reaches the server when it runs on this Mac.
///
/// The app signed in at http://192.168.50.15:8098 — this Mac's own address on the
/// home network — and kept using it for a server on the same machine. Away from
/// that network the address belongs to nobody, so requests waited to time out
/// instead of failing at once (one launch took twenty-four minutes to admit it
/// was offline), a new address from the router would lose the app its own
/// server, and turning off "Share on my home network" would cut it off entirely.
///
/// A server on this Mac is reached at 127.0.0.1, on the saved port. "On this
/// Mac" means the record the server keeps of itself here — the witness file —
/// names the saved server's id; it is read from disk, so it holds whether or not
/// the server is running. Only the address in memory changes: the saved sign-in
/// is left as typed, and a server on another machine never matches.
public enum LocalServerRoute {

    /// The loopback form of the saved address when this Mac's server is the
    /// saved one; otherwise the saved address, untouched.
    public static func url(saved: URL, savedServerId: String, localServerId: String?) -> URL {
        guard let localServerId, sameServer(localServerId, savedServerId),
              var parts = URLComponents(url: saved, resolvingAgainstBaseURL: false),
              parts.host != "127.0.0.1"
        else { return saved }
        parts.host = "127.0.0.1"
        return parts.url ?? saved
    }

    /// The session to use: the saved one, with its address routed. See `url`.
    public static func routed(_ session: JellyfinSession, localServerId: String?) -> JellyfinSession {
        let address = url(saved: session.serverURL, savedServerId: session.serverId,
                          localServerId: localServerId)
        guard address != session.serverURL else { return session }
        return JellyfinSession(
            serverURL: address, serverName: session.serverName, serverId: session.serverId,
            userId: session.userId, userName: session.userName, deviceId: session.deviceId
        )
    }

    /// The id in the server's own record on this Mac, if there is one.
    public static func witnessedServerId(at path: URL = witnessFile) -> String? {
        guard let data = try? Data(contentsOf: path),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let id = object["serverId"] as? String, !id.isEmpty
        else { return nil }
        return id
    }

    /// Where Lumiere Server keeps that record. See LumiereServer's config.
    public static var witnessFile: URL {
        FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent("Library/Preferences/com.lumiere.server.witness.json")
    }

    /// Ids compare without case or dashes: Jellyfin writes both forms.
    static func sameServer(_ a: String, _ b: String) -> Bool {
        let plain = { (id: String) in id.lowercased().replacingOccurrences(of: "-", with: "") }
        return !a.isEmpty && plain(a) == plain(b)
    }
}
