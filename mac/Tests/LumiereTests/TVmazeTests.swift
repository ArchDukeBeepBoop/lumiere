import Foundation
import TestKit
import LumiereKit

/// TVmaze's search response, decoded. The shape is TVmaze's own; the show is made up.
@MainActor
func registerTVmazeTests(_ t: TestRunner) {
    t.suite("TVmaze") { t in

        t.test("a search hit becomes a match carrying TheTVDB's and IMDb's ids") {
            let json = """
            [{"score": 0.9, "show": {"id": 4242, "name": "Paper Tower",
              "premiered": "2019-10-03",
              "summary": "<p><b>Paper Tower</b> is about books &amp; the people who love them.</p>",
              "image": {"medium": "https://static.tvmaze.com/uploads/images/medium_portrait/1/1.jpg",
                        "original": "https://static.tvmaze.com/uploads/images/original_untouched/1/1.jpg"},
              "externals": {"tvrage": null, "thetvdb": 366431, "imdb": "tt0000001"}}},
             {"score": 0.4, "show": {"id": 7, "name": "Paper Tower Shorts", "premiered": null,
              "summary": null, "image": null, "externals": {"tvrage": null, "thetvdb": null, "imdb": null}}}]
            """
            let matches = try ProviderSearch.matches(fromTVmaze: Data(json.utf8))
            t.expectEqual(matches.count, 2)
            t.expectEqual(matches[0].providerId, "4242")
            t.expectEqual(matches[0].year, 2019)
            t.expectEqual(matches[0].jellyfinProviderKey, "TvMaze")
            t.expectEqual(matches[0].overview, "Paper Tower is about books & the people who love them.")
            t.expectEqual(matches[0].posterURL?.host, "static.tvmaze.com")
            t.expectEqual(matches[0].otherIds, ["Tvdb": "366431", "Imdb": "tt0000001"])
            // Nulls everywhere are an ordinary, sparse entry — not a failure.
            t.expectEqual(matches[1].year, nil)
            t.expectEqual(matches[1].otherIds, [:])
        }

        t.test("TVmaze needs no key, and asks only its own host") {
            t.expect(!MetadataProvider.tvmaze.needsKey)
            t.expectEqual(MetadataProvider.tvmaze.host, "api.tvmaze.com")
        }
    }
}
