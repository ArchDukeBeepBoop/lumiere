import Foundation

/// What Library Health makes of a report: the verdict, what can be mended at once, and how
/// each finding reads. Pure.
public enum HealthPlan {
    public struct Step: Identifiable, Equatable, Sendable {
        public let mend: HealthMend
        public let count: Int
        public var id: String { mend.rawValue }
    }

    /// The repairs that need nobody's choice, in the order they are run, for what is here.
    public static func steps(_ issues: [LibraryHealthIssue]) -> [Step] {
        HealthMend.allCases.compactMap { mend in
            let count = issues.filter { HealthKind.named($0.kind).mend == mend }.reduce(0) { $0 + $1.shown }
            return count > 0 ? Step(mend: mend, count: count) : nil
        }
    }

    /// The findings of one group, the most first.
    public static func found(_ issues: [LibraryHealthIssue], in group: HealthKind.Group) -> [LibraryHealthIssue] {
        issues.filter { $0.shown > 0 && HealthKind.named($0.kind).group == group }.sorted { $0.shown > $1.shown }
    }

    /// What was looked for and not found.
    public static func well(_ issues: [LibraryHealthIssue]) -> [LibraryHealthIssue] {
        issues.filter { $0.shown == 0 && $0.off != true }
    }

    /// "2 things to look at first, 3 that Lumiere can mend, 5 for you to decide."
    public static func verdict(_ issues: [LibraryHealthIssue]) -> String {
        let phrases: [(HealthKind.Group, String)] = [
            (.first, "to look at first"), (.mends, "that Lumiere can mend"), (.yours, "for you to decide"),
        ]
        let counts = phrases.map { ($0.1, found(issues, in: $0.0).count) }.filter { $0.1 > 0 }
        if let first = counts.first {
            let rest = counts.dropFirst().map { ", \($0.1) \($0.0)" }.joined()
            return "\(first.1) \(first.1 == 1 ? "thing" : "things") \(first.0)\(rest)."
        }
        // Episodes that are simply not here yet are no fault of the library's.
        return "Nothing is wrong."
    }

    /// Every word typed is somewhere in the finding.
    public static func matching(_ samples: [LibraryHealthIssue.Sample], _ query: String, gaps: Gaps = .all) -> [LibraryHealthIssue.Sample] {
        let typed = SettingsSearch.words(query)
        return samples.filter { sample in
            guard gaps.takes(sample) else { return false }
            let text = SettingsSearch.words("\(sample.name) \((sample.path as NSString).lastPathComponent) \((sample.parts ?? []).map(\.name).joined(separator: " "))")
            return typed.allSatisfy { word in text.contains { $0.hasPrefix(word) } }
        }
    }

    /// A gap is usually a failed download; what aired since is only not here yet.
    public enum Gaps: String, CaseIterable, Sendable {
        case all = "Everything", holes = "Gaps", aired = "Aired since"

        func takes(_ sample: LibraryHealthIssue.Sample) -> Bool {
            let seasons = sample.parts ?? []
            return switch self {
            case .all: true
            case .holes: seasons.contains { $0.name.contains(" missing") }
            case .aired: seasons.contains { $0.name.contains(" aired since") }
            }
        }
    }
}

public extension LibraryHealthIssue.Sample {
    /// The title alone, and what is wrong with it. The server gives most in one line.
    func lines(as kind: String) -> (title: String, detail: String?) {
        let halves = name.components(separatedBy: " — ")
        switch kind {
        case "UnplacedFiles":
            return ((path as NSString).lastPathComponent, halves.first)
        case "MissingEpisodes", "MisfiledEpisodes", "OrderSuggestions", "DuplicateCopies", "DuplicateEpisodes":
            guard halves.count > 1 else { return (name, nil) }
            return (halves[0], halves.dropFirst().joined(separator: " — "))
        default:
            return (name, trouble)
        }
    }
}

public extension HealthKind {
    /// Named only when there is some: a line saying none were found, or a search that offers it,
    /// would tell anyone at the Mac that there is something to look for.
    var isToldOnlyWhenFound: Bool { id == "PrivateNames" }
}
