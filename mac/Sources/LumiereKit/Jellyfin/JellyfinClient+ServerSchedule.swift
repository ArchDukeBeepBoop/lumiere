import Foundation

/// Lumiere's server: its own settings and background work. A real Jellyfin
/// has none of this and answers 404, which reads as nil.
public struct ServerSchedule: Codable, Sendable, Equatable {
    public var watchedPercent: Int
    public var resumeWeeks: Int
    public var scanEveryHours: Int
    /// Work on the drive whenever it is plugged in. Off, the default, the
    /// server leaves it alone until some Lumiere app is in use. Optional, so
    /// a server from before the setting still decodes.
    public var alwaysWorks: Bool?
    public var listensOnNetwork: Bool?
    /// Collections made from the movie database's film series, room by room.
    public var autoCollections: Bool?
    /// Photos for artists that have none, from Wikimedia Commons.
    public var artistPhotos: Bool?
    public var addresses: [String]?
    /// Home-network devices refused before sign-in.
    public var blockedAddresses: [String]?
    public var lastAutoScan: String?
    public var waiting: String?

    enum CodingKeys: String, CodingKey {
        case watchedPercent = "WatchedPercent", resumeWeeks = "ResumeWeeks"
        case scanEveryHours = "ScanEveryHours", alwaysWorks = "AlwaysWorks"
        case lastAutoScan = "LastAutoScan", waiting = "Waiting"
        case autoCollections = "AutoCollections", listensOnNetwork = "ListensOnNetwork", addresses = "Addresses"
        case blockedAddresses = "BlockedAddresses", artistPhotos = "ArtistPhotos"
    }
}

public extension JellyfinClient {
    func serverSchedule() async -> ServerSchedule? {
        try? await send(ServerSchedule.self, path: "Lumiere/Server")
    }

    func setServerSchedule(_ schedule: ServerSchedule) async -> ServerSchedule? {
        guard let body = try? JSONEncoder().encode(schedule) else { return nil }
        return try? await send(ServerSchedule.self, path: "Lumiere/Server", method: "POST", body: body)
    }
}
