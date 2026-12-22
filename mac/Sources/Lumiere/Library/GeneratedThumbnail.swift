import Foundation
import LumiereKit

/// Replaces an episode's scraped thumbnail with a frame from the file itself.
///
/// The problem it solves is visible on any merged anime series: sixteen files that
/// the scraper matched to one listing all carry the *same* still, because the
/// listing has one still and they were all told they were that episode. Renumbering
/// them fixes the names and does nothing for the pictures.
///
/// The server takes the frame — one seek into the file, a fifth of the way in —
/// and makes it the item's picture, so every client sees it. It used to be cut
/// here from the server's scrubbing previews, which needed the whole file decoded
/// first; those are gone.
///
/// The item is then frozen, so the next scrape cannot put the duplicate back —
/// the same reason the renumbering locks the name. The cost is stated where it is
/// offered: the lock freezes the whole item.
enum GeneratedThumbnail {

    /// Asks for the frame, and freezes the item so a refresh cannot undo it.
    ///
    /// - Parameter locksItem: whether to freeze. Only ever false where the caller
    ///   has already frozen the item in the same pass, since the lock is a whole
    ///   extra round trip per episode and a sweep is hundreds of them.
    static func apply(itemId: String, client: JellyfinClient, locksItem: Bool = true) async throws {
        try await client.takeFrame(itemId: itemId)
        // After the frame, never before. Freezing first would leave an item frozen
        // for a thumbnail that then failed to arrive.
        if locksItem {
            try await client.updateItem(itemId: itemId, edit: ItemEdit(lockAll: true))
        }
    }
}
