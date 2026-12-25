import Foundation

/// An anime season — "Fall 2024" — as the industry counts them: by the month
/// a show began. Winter is January to March, spring April to June, summer
/// July to September, fall October to December. Read from each title's
/// premiere date, so no lookup is needed and a film counts by its release.
public struct AnimeSeason: Hashable, Sendable, Identifiable, Comparable {
    public enum Quarter: Int, CaseIterable, Sendable {
        case winter = 1, spring, summer, fall

        public var name: String {
            switch self {
            case .winter: return "Winter"
            case .spring: return "Spring"
            case .summer: return "Summer"
            case .fall: return "Fall"
            }
        }
    }

    public let year: Int
    public let quarter: Quarter

    public init(year: Int, quarter: Quarter) {
        self.year = year
        self.quarter = quarter
    }

    /// The season a date in a month falls in.
    public init?(year: Int, month: Int) {
        guard (1...12).contains(month), let quarter = Quarter(rawValue: (month - 1) / 3 + 1) else { return nil }
        self.init(year: year, quarter: quarter)
    }

    /// "2024-4".
    public var id: String { "\(year)-\(quarter.rawValue)" }

    /// "Fall 2024".
    public var title: String { "\(quarter.name) \(year)" }

    public static func < (a: AnimeSeason, b: AnimeSeason) -> Bool {
        (a.year, a.quarter.rawValue) < (b.year, b.quarter.rawValue)
    }
}
