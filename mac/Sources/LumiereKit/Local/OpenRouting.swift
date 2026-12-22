import Foundation

/// What opening a file does to the player: start it, or replace what plays.
///
/// Every player does the same thing when a file is opened from Finder while a
/// video is up: the new file replaces the old one in the same window. Lumiere
/// set `nowPlayingItemId` and nothing else, and the player — built once for the
/// item it opened with — went on playing the old video, the new one silently
/// dropped. And because Next and Previous switch inside the player without
/// touching that id, reopening the first file after a Next changed nothing at
/// all: the id was already the one asked for.
///
/// So a replacement is its own request with a serial number, and two requests
/// for the same file are still two requests.
public struct PlaybackReplacement: Equatable, Sendable {
    public let itemId: String
    public let serial: Int

    public init(itemId: String, serial: Int) {
        self.itemId = itemId
        self.serial = serial
    }
}

public enum OpenRouting: Equatable, Sendable {
    /// Nothing is playing: open the player on this item.
    case start(String)
    /// A video is up: switch it to this item in place.
    case replace(PlaybackReplacement)

    /// - Parameters:
    ///   - playing: the item the player was opened on, if it is open.
    ///   - previous: the last replacement asked for, so the serial moves on.
    public static func route(opened id: String, playing: String?, previous: PlaybackReplacement?) -> OpenRouting {
        guard playing != nil else { return .start(id) }
        return .replace(PlaybackReplacement(itemId: id, serial: (previous?.serial ?? 0) + 1))
    }
}
