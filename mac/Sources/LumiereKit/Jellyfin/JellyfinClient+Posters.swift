import Foundation

/// Where posters came from, and which site's wins. Lumiere Server, level 12.
/// See the server's `api/poster_preference.go` and `store/poster_source.go`.
public extension JellyfinClient {

    private struct Sources: Decodable, Sendable { let Sources: [String: String] }
    private struct Preference: Decodable, Sendable { let Prefer: String }

    /// Every poster's source, by item id — once, for titles cached before items
    /// carried it.
    func posterSources() async throws -> [String: String] {
        try await send(Sources.self, path: "Lumiere/Metadata/PosterSources").Sources
    }

    func posterPreference() async throws -> PosterSource.Site {
        let prefer = try await send(Preference.self, path: "Lumiere/Metadata/PosterPreference").Prefer
        return PosterSource.Site(rawValue: prefer) ?? .tmdb
    }

    /// Chooses the site; the server changes the posters in the background.
    func setPosterPreference(_ site: PosterSource.Site) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["Prefer": site.rawValue])
        _ = try await sendData(path: "Lumiere/Metadata/PosterPreference", method: "POST", body: body)
    }
}
