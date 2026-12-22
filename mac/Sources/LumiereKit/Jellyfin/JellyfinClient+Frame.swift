import Foundation

public extension JellyfinClient {
    /// Asks the server to take a frame from the file and make it the item's
    /// picture — "Use Frame from File". One seek on the server; it used to be
    /// cut from scrubbing previews, which are gone.
    func takeFrame(itemId: String) async throws {
        try await sendVoid(path: "Lumiere/Items/\(itemId)/Frame", method: "POST")
    }
}
