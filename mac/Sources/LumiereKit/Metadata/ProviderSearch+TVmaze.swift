import Foundation

/// TVmaze, the one provider that needs no key.
///
/// Its show search is open — no sign-up, no token — and for anime it is often the
/// listing whose seasons match how a release is split, where TMDB folds two cours
/// into one season. TV only: it has no films, and saying so beats an empty list
/// that reads as "no matches".
extension ProviderSearch {

    struct TVmazeHit: Decodable {
        let show: TVmazeShow
    }

    struct TVmazeShow: Decodable {
        let id: Int
        let name: String
        let premiered: String?
        let summary: String?
        let image: Images?
        let externals: Externals?

        struct Images: Decodable {
            let medium: String?
            let original: String?
        }

        struct Externals: Decodable {
            let thetvdb: Int?
            let imdb: String?
        }
    }

    static func searchTVmaze(query: String, isSeries: Bool) async throws -> [ProviderMatch] {
        guard isSeries else {
            throw SearchError.failed("TVmaze lists TV shows only. Use TMDB or IMDb for a film.")
        }
        var components = URLComponents(string: "https://\(MetadataProvider.tvmaze.host)/search/shows")
        components?.queryItems = [URLQueryItem(name: "q", value: query)]
        guard let url = components?.url else { throw SearchError.failed("Bad search URL.") }

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(from: url)
        } catch {
            throw SearchError.failed(error.localizedDescription)
        }
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            // 429 is its rate limit: twenty calls in ten seconds.
            throw SearchError.failed(http.statusCode == 429
                ? "TVmaze is limiting requests. Try again in a few seconds."
                : "TVmaze returned \(http.statusCode).")
        }
        return try matches(fromTVmaze: data)
    }

    /// Pure, so the decoding is tested against TVmaze's real response shape.
    public static func matches(fromTVmaze data: Data) throws -> [ProviderMatch] {
        try JSONDecoder().decode([TVmazeHit].self, from: data).map { hit in
            let show = hit.show
            var others: [String: String] = [:]
            if let tvdb = show.externals?.thetvdb { others["Tvdb"] = String(tvdb) }
            if let imdb = show.externals?.imdb, !imdb.isEmpty { others["Imdb"] = imdb }
            return ProviderMatch(
                provider: .tvmaze,
                providerId: String(show.id),
                title: show.name,
                year: year(from: show.premiered),
                overview: show.summary.map(plainText),
                posterURL: (show.image?.original ?? show.image?.medium).flatMap(URL.init(string:)),
                otherIds: others
            )
        }
    }

    /// TVmaze writes its summaries as HTML: `<p><b>Show</b> is…</p>`.
    static func plainText(_ html: String) -> String {
        html.replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
