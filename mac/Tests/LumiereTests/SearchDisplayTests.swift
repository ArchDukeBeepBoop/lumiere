import Foundation
import TestKit
import LumiereKit

/// What the search page says while it searches.
@MainActor
func registerSearchDisplayTests(_ t: TestRunner) {
    t.suite("Search page states") { t in
        t.test("regression: text not yet searched is searching, never 'no matches'") {
            // "No matches for "frieren"" showed for a second before 51 results arrived.
            t.expectEqual(SearchDisplay.choose(query: "frieren", localAnswered: nil, serverAnswered: nil,
                                               resultCount: 0), .searching)
            t.expectEqual(SearchDisplay.choose(query: "frieren", localAnswered: "frieren", serverAnswered: nil,
                                               resultCount: 0), .searching, "the server has not answered yet")
            t.expectEqual(SearchDisplay.choose(query: "frieren", localAnswered: "frie", serverAnswered: "frie",
                                               resultCount: 0), .searching, "answers for other text are not answers")
        }
        t.test("no matches only once both halves answered for exactly this text") {
            t.expectEqual(SearchDisplay.choose(query: "zzzz", localAnswered: "zzzz", serverAnswered: "zzzz",
                                               resultCount: 0), .noResults)
            t.expectEqual(SearchDisplay.choose(query: " zzzz ", localAnswered: "zzzz", serverAnswered: "zzzz",
                                               resultCount: 0), .noResults, "the field's spaces are not the term")
        }
        t.test("results stay up while a longer term searches; empty text is the prompt") {
            t.expectEqual(SearchDisplay.choose(query: "frieren", localAnswered: "frie", serverAnswered: nil,
                                               resultCount: 12), .results)
            t.expectEqual(SearchDisplay.choose(query: "  ", localAnswered: nil, serverAnswered: nil,
                                               resultCount: 0), .prompt)
        }
    }
}
