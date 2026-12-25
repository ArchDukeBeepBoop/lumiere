import Foundation

/// Whether the player may open an address on the way to playing the one asked for.
///
/// mpv looks at what a file holds, not what it is called: one named .mkv with a
/// playlist inside made it open whatever web address the playlist gave, telling
/// a stranger who was watching and when (found 2026-12-24). Only the address
/// asked for opens, unless that address is itself a playlist.
public enum OpenedAddress {
    public static func mayOpen(_ address: String, asked: String) -> Bool {
        plain(address) == plain(asked) || isList(asked)
    }

    /// mpv turns a file's URL into its path before opening it.
    private static func plain(_ address: String) -> String {
        guard let url = URL(string: address), url.isFileURL else {
            return address.hasPrefix("/") ? (address as NSString).standardizingPath : address
        }
        return (url.path as NSString).standardizingPath
    }

    static func isList(_ address: String) -> Bool {
        let path = URL(string: address)?.path ?? address
        return ["m3u", "m3u8", "pls"].contains((path as NSString).pathExtension.lowercased())
    }
}
