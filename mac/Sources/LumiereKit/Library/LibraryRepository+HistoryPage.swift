import Foundation
import GRDB

public extension LibraryRepository {
    /// Everything watched, newest first: films, episodes and videos with a
    /// last-played date, through `visible` so the room's rule holds
    /// (2026-12-21, the History page). Walks `userData_on_played_recent`.
    func history(limit: Int = 3_000) async throws -> [LibraryEntry] {
        let rows: [LibraryEntry] = try await database.writer.read { [visibleServerIds] db in
            let watched = TableAlias()
            let request = ItemRecord
                .filter(visibleServerIds.contains(Column("serverId")))
                .filter(["Movie", "Episode", "Video"].contains(Column("type")))
                .including(required: ItemRecord.userDataAssociation.aliased(watched)
                    .filter(Column("lastPlayedDate") != nil))
                .order(watched[Column("lastPlayedDate")].desc)
                .limit(limit)
            return try LibraryEntry.fetchAll(db, request)
        }
        return await visible(rows)
    }
}

/// History grouped the way a person remembers it: Today, Yesterday, the days
/// of this week by name, then months. Pure.
public enum HistoryDays {
    public struct Group: Identifiable, Sendable {
        public let title: String
        public let entries: [LibraryEntry]
        public var id: String { title }
    }

    public static func group(_ entries: [LibraryEntry], now: Date, calendar: Calendar) -> [Group] {
        var order: [String] = []
        var byTitle: [String: [LibraryEntry]] = [:]
        for entry in entries {
            guard let date = entry.userData?.lastPlayedDate else { continue }
            let title = label(date, now: now, calendar: calendar)
            if byTitle[title] == nil { order.append(title) }
            byTitle[title, default: []].append(entry)
        }
        return order.map { Group(title: $0, entries: byTitle[$0] ?? []) }
    }

    static func label(_ date: Date, now: Date, calendar: Calendar) -> String {
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: date),
                                           to: calendar.startOfDay(for: now)).day ?? 0
        let format = DateFormatter()
        format.calendar = calendar
        format.timeZone = calendar.timeZone
        format.locale = Locale(identifier: "en_US_POSIX")
        switch days {
        case ..<1: return "Today"
        case 1: return "Yesterday"
        case 2..<7:
            format.dateFormat = "EEEE"
            return format.string(from: date)
        default:
            let sameYear = calendar.component(.year, from: date) == calendar.component(.year, from: now)
            format.dateFormat = sameYear ? "MMMM" : "MMMM yyyy"
            return format.string(from: date)
        }
    }
}
