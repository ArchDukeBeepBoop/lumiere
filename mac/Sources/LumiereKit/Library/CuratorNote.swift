import Foundation

/// The curator's voice (IDENTITY.md §4): one short, true sentence about your
/// own library, or nothing.
///
/// Pure, like `SpotlightReason`, and for the same reason: each sentence is a
/// claim about someone's evening, and a wrong one is worse than silence. Every
/// sentence the app can say is a template here with a test beside it; none is
/// generated. A note returns nil whenever its data cannot prove it — most
/// shelves on most days say nothing, and that is correct.
///
/// Never in the private room: the voice names titles, and nothing should say
/// what is in the room. Callers pass `voiced: false` there and get nil.
public enum CuratorNote {

    /// The longest a note may run; longer reads as a paragraph, not a remark.
    public static let maxLength = 80

    // MARK: - Under the hero

    /// Replaces the old news line: new episodes of what you follow, and the
    /// next film of a series under way.
    public static func hero(newEpisodes: Int, nextFilm: String?, voiced: Bool) -> String? {
        guard voiced else { return nil }
        var parts: [String] = []
        if newEpisodes > 0 {
            parts.append("\(count(newEpisodes, "new episode")) of shows you are watching")
        }
        if let nextFilm, !nextFilm.isEmpty {
            parts.append(parts.isEmpty ? "The next film in a series you started: \(nextFilm)"
                                       : "and the next film in a series: \(nextFilm)")
        }
        return sentence(parts.joined(separator: ", "))
    }

    // MARK: - Shelves

    /// Continue Watching: where you left the one touched most recently.
    /// "You left Cunk on Cinema with ten minutes to go, on Tuesday."
    public static func resume(_ entries: [LibraryEntry], now: Date, calendar: Calendar = .current,
                              voiced: Bool) -> String? {
        guard voiced,
              let last = entries.filter({ $0.userData?.lastPlayedDate != nil })
                  .max(by: { $0.userData!.lastPlayedDate! < $1.userData!.lastPlayedDate! }),
              let played = last.userData?.lastPlayedDate,
              let runtime = last.item.runtimeSeconds, let data = last.userData, data.isInProgress
        else { return nil }
        let minutes = Int((runtime - data.resumeSeconds) / 60)
        guard minutes >= 1 else { return nil }
        let title = last.item.seriesName ?? last.item.name
        let left = minutes >= 90 ? "over an hour" : count(minutes, "minute")
        return sentence("You left \(title) with \(left) to go, \(when(played, now: now, calendar: calendar))")
    }

    /// Next Up: how many have something new since you last watched.
    public static func nextUp(_ entries: [LibraryEntry], newIds: Set<String>, voiced: Bool) -> String? {
        guard voiced else { return nil }
        let fresh = entries.filter { newIds.contains($0.id) }.count
        guard fresh >= 2 else { return nil }
        return sentence("\(count(fresh, "of these", plural: "of these")) arrived since you last watched")
    }

    /// New arrivals: how many came this week, or what most of them share.
    /// "Six arrived this week." / "Mostly from the 1990s."
    public static func arrivals(_ entries: [LibraryEntry], now: Date, voiced: Bool) -> String? {
        guard voiced, entries.count >= 4 else { return nil }
        let week = now.addingTimeInterval(-7 * 86_400)
        let thisWeek = entries.filter { ($0.item.contentDate ?? $0.item.dateCreated ?? .distantPast) >= week }.count
        if thisWeek >= 3 { return sentence("\(count(thisWeek, "arrived this week", plural: "arrived this week"))") }
        return decade(entries)
    }

    /// When at least 60% of a shelf shares a decade, and that decade is not
    /// simply "now" — a row of this year's titles saying so is no news.
    public static func decade(_ entries: [LibraryEntry], now: Date = Date(),
                              calendar: Calendar = .current) -> String? {
        let decades = entries.compactMap { $0.item.productionYear.map { $0 / 10 * 10 } }
        guard decades.count >= 4 else { return nil }
        let counts = Dictionary(grouping: decades, by: { $0 }).mapValues(\.count)
        guard let (top, n) = counts.max(by: { $0.value < $1.value }),
              Double(n) / Double(entries.count) >= 0.6,
              top != calendar.component(.year, from: now) / 10 * 10 else { return nil }
        return sentence("Mostly from the \(top)s")
    }

    // MARK: - Words

    static let words = ["no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"]

    /// "Two new episodes", "12 new episodes", "One new episode".
    static func count(_ n: Int, _ noun: String, plural: String? = nil) -> String {
        let number = n < words.count ? words[n] : String(n)
        let word = n == 1 ? noun : (plural ?? noun + "s")
        return "\(number) \(word)"
    }

    /// "today", "yesterday", "on Tuesday", "last week", "in March", "in March 2025".
    static func when(_ date: Date, now: Date, calendar: Calendar) -> String {
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: date),
                                           to: calendar.startOfDay(for: now)).day ?? 0
        let format = DateFormatter()
        format.calendar = calendar
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = calendar.timeZone
        switch days {
        case ...0: return "today"
        case 1: return "yesterday"
        case 2...6: format.dateFormat = "EEEE"; return "on " + format.string(from: date)
        case 7...13: return "last week"
        default:
            let sameYear = calendar.component(.year, from: date) == calendar.component(.year, from: now)
            format.dateFormat = sameYear ? "MMMM" : "MMMM yyyy"
            return "in " + format.string(from: date)
        }
    }

    /// Capital first, full stop last, nil when empty or too long to be a remark.
    static func sentence(_ text: String) -> String? {
        guard !text.isEmpty else { return nil }
        let full = text.prefix(1).uppercased() + text.dropFirst() + "."
        return full.count <= maxLength ? full : nil
    }
}
