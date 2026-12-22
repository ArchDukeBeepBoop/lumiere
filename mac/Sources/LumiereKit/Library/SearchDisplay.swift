import Foundation

/// What the search page shows for the text in its field.
///
/// It said "No matches for "frieren"" for a second while the library — which
/// holds Frieren — was still being searched: the field had the new text and the
/// results were not in yet, and "not answered yet" was drawn as "nothing". Now
/// nothing found is said only once the local search and the server have both
/// answered for exactly that text; until then the page is searching.
public enum SearchDisplay: Equatable, Sendable {
    case prompt, searching, noResults, results

    /// - Parameters:
    ///   - localAnswered: the text the local results on hand were found for.
    ///   - serverAnswered: the text the server last answered (or timed out) for.
    ///   - resultCount: results on hand, whatever text they were found for.
    public static func choose(query: String, localAnswered: String?, serverAnswered: String?,
                              resultCount: Int) -> SearchDisplay {
        let term = query.trimmingCharacters(in: .whitespaces)
        if term.isEmpty { return .prompt }
        // Results for a shorter term stay up while a longer one is searched:
        // they narrow in a moment, and blanking them would flicker every keystroke.
        if resultCount > 0 { return .results }
        if localAnswered == term && serverAnswered == term { return .noResults }
        return .searching
    }
}
