import Foundation

/// When a disk's connection dropped. macOS counts the drops since the Mac started but not when
/// they were, so each look is compared with the one before.
public struct DropLog: Codable, Equatable, Sendable {
    public struct Drops: Codable, Equatable, Sendable {
        var at: Date
        var count: Int
        /// Seen within minutes. Otherwise Lumiere was not running, and `at` is when it looked again.
        var isTimed: Bool
        /// The disk was asleep at the look before. A cable drops a disk that is working; one that
        /// macOS has put to sleep drops by itself, when it takes too long to answer.
        var wasAsleep: Bool
    }

    /// The first look, and what macOS had counted by then, since `counting`.
    let began: Date
    let earlier: Int
    let counting: Date
    private var macStarted: Date
    private var count: Int
    private var seen: Date
    private var isAsleep: Bool
    public private(set) var drops: [Drops] = []

    static let week: TimeInterval = 7 * 86_400
    static let kept: TimeInterval = 60 * 86_400

    public init(count: Int, macStarted: Date, isAsleep: Bool, now: Date) {
        (began, earlier, counting) = (now, count, macStarted)
        (self.macStarted, self.count, self.isAsleep, seen) = (macStarted, count, isAsleep, now)
    }

    /// Takes in macOS's count. Returns how many drops are new.
    @discardableResult
    public mutating func see(count now: Int, macStarted start: Date, isAsleep: Bool, at time: Date) -> Int {
        // After a restart macOS counts from nought again. Its start moves a little with the clock.
        let isSameStart = abs(start.timeIntervalSince(macStarted)) < 300
        // Until then it only goes up. A lower one is a misreading, and what it rises from is not news.
        let now = isSameStart ? max(now, count) : now
        let new = isSameStart ? now - count : now
        if new > 0 {
            let isTimed = time.timeIntervalSince(seen) < 600
            drops.append(Drops(at: time, count: new, isTimed: isTimed, wasAsleep: isTimed && self.isAsleep))
            // The newest stays however old: the menu says how long the connection has held.
            drops.removeAll { time.timeIntervalSince($0.at) > Self.kept }
        }
        (count, macStarted, self.isAsleep, seen) = (now, start, isAsleep, time)
        return new
    }

    public var lastWasAsleep: Bool { drops.last?.wasAsleep ?? false }

    /// For the menu: how long the connection has held, then a week beside the week before it,
    /// which is what tells whether a change helped.
    public func lines(now: Date, calendar: Calendar = .current, locale: Locale = .current) -> [String] {
        func day(_ date: Date) -> String {
            if calendar.isDate(date, inSameDayAs: now) { return "today" }
            if let before = calendar.date(byAdding: .day, value: -1, to: now), calendar.isDate(date, inSameDayAs: before) {
                return "yesterday"
            }
            return "on " + plain(date)
        }
        func style(_ s: Date.FormatStyle) -> Date.FormatStyle {
            var s = s
            (s.locale, s.calendar, s.timeZone) = (locale, calendar, calendar.timeZone)
            return s
        }
        func plain(_ date: Date) -> String { date.formatted(style(.dateTime.day().month(.wide))) }
        func times(_ n: Int) -> String { n == 0 ? "No drops" : n == 1 ? "1 drop" : "\(n) drops" }
        func sum(from: TimeInterval, to: TimeInterval) -> Int {
            drops.filter { (from..<to).contains(now.timeIntervalSince($0.at)) }.reduce(0) { $0 + $1.count }
        }

        var said: [String] = []
        if let last = drops.last, last.isTimed {
            said.append("Connection last dropped \(day(last.at)) at \(last.at.formatted(style(.dateTime.hour().minute())))"
                + (last.wasAsleep ? ", while the disk was asleep" : ""))
        } else {
            said.append("No dropped connection since \(plain(drops.last?.at ?? (earlier > 0 ? began : counting)))")
        }
        let age = now.timeIntervalSince(began)
        let week = sum(from: 0, to: Self.week), before = sum(from: Self.week, to: 2 * Self.week)
        if age < Self.week {
            // Not a week's record yet, so beside it goes what macOS had counted before.
            let days = max(1, calendar.dateComponents([.day], from: counting, to: began).day ?? 1)
            let past = earlier > 0 ? "\(times(earlier)) in the \(days == 1 ? "day" : "\(days) days") before" : nil
            let parts = [week > 0 ? "\(times(week)) since \(plain(began))" : nil, past].compactMap { $0 }
            if !parts.isEmpty { said.append(parts.joined(separator: ", ")) }
        } else if week + before > 0 {
            said.append("\(times(week)) in the last 7 days" + (age < 2 * Self.week ? "" : ", \(before) in the 7 before"))
        }
        return said
    }
}
