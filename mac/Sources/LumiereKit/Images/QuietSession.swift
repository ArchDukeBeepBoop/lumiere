import Foundation

/// Web requests that leave nothing on this Mac's disk.
///
/// `URLSession.shared` keeps what it fetches in a cache file of macOS's own.
/// The posters Identify offers went there, private titles' among them, where
/// neither the room nor "clear the cache" reached them (found 2026-12-24).
/// Everything goes through here or names what it keeps; a test holds the
/// sources to it.
public enum QuietSession {
    public static let shared = URLSession(configuration: configuration())

    /// Nothing cached, no cookies, no saved passwords.
    public static func configuration() -> URLSessionConfiguration {
        let config = URLSessionConfiguration.ephemeral
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.urlCredentialStorage = nil
        return config
    }

    /// Empties what earlier versions left, and leaves macOS nowhere to put more.
    public static func forgetOldCache() {
        URLCache.shared.removeAllCachedResponses()
        URLCache.shared = URLCache(memoryCapacity: 0, diskCapacity: 0)
    }
}
