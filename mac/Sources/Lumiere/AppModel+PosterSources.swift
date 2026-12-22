import Foundation
import LumiereKit

/// "Poster from AniList" for titles cached before the server sent it.
extension AppModel {
    static let posterSourcesFilledKey = "posterSourcesFilled"

    /// Once per Mac: every poster's source in one request, written into the
    /// cache. A failure leaves the flag unset and tries again next launch —
    /// no answer is not "no sources", and nothing is cleared for it.
    func fillPosterSourcesOnce() async {
        guard !UserDefaults.standard.bool(forKey: Self.posterSourcesFilledKey),
              let client, let repository else { return }
        do {
            let sources = try await client.posterSources()
            try await repository.fillPosterSources(sources)
            UserDefaults.standard.set(true, forKey: Self.posterSourcesFilledKey)
            Diagnostics.log("[posters] sources filled for \(sources.count) titles")
        } catch {
            // Deliberately quiet: a label in a menu, retried at the next launch.
            Diagnostics.log("[posters] sources not filled: \(error)")
        }
    }
}
