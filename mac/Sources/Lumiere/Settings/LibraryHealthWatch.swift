import Foundation
import Observation
import LumiereKit

/// Whether the library has picked up new damage since you last looked.
///
/// The Library Health card answers "what is wrong" only when opened, and a
/// new unreadable file or a hollow show is exactly the thing nobody goes
/// looking for. This checks after every sync and raises a dot on Settings
/// when any count has grown past what you last saw. Opening the card is the
/// acknowledgement.
@MainActor
@Observable
final class LibraryHealthWatch {

    static let shared = LibraryHealthWatch()

    /// Kinds whose count has grown since the card was last opened.
    private(set) var grown: Set<String> = []

    /// Set by `HomeTimings` when rebuilds have been slow; raises the dot too.
    var homeIsSlow = false

    var hasNews: Bool { !grown.isEmpty || homeIsSlow }

    /// Each room is told of its own findings, so each has its own counts.
    private static func seenKey(_ inRoom: Bool) -> String { inRoom ? "libraryHealthSeenInRoom" : "libraryHealthSeen" }

    func clearForRoomChange() { grown = [] }

    /// Compares the server's counts with the ones last acknowledged.
    func update(with issues: [LibraryHealthIssue], inRoom: Bool) {
        let seen = UserDefaults.standard.dictionary(forKey: Self.seenKey(inRoom)) as? [String: Int]
        guard let seen else {
            // First run: today's counts are the baseline, not news.
            acknowledge(issues, inRoom: inRoom)
            return
        }
        grown = LibraryHealthIssue.grown(issues, since: seen)
    }

    /// Marks the counts on screen as seen.
    func acknowledge(_ issues: [LibraryHealthIssue], inRoom: Bool) {
        let counts = Dictionary(issues.map { ($0.kind, $0.shown) }, uniquingKeysWith: { first, _ in first })
        UserDefaults.standard.set(counts, forKey: Self.seenKey(inRoom))
        grown = []
    }
}
