/// Music's own switches. The Mac's rather than a room's: see `RoomPreferences`.
public extension Preference {
    /// Loud songs turned down to the level of the rest. See `Loudness`.
    static let musicEvensVolume = Key("musicEvensVolume", default: true)
    /// Songs that go with the last one follow it when the queue runs out.
    static let musicKeepsPlaying = Key("musicKeepsPlaying", default: true)
    /// The queue is there again after a quit, paused where it stopped.
    static let musicRemembersQueue = Key("musicRemembersQueue", default: true)
}
