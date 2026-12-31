import Foundation

/// The order a folder library is shown in, each library its own.
public enum FolderArrangement: String, CaseIterable, Sendable, Identifiable {
    case name, newest, longest, unwatched

    public static let storageKey = "folderArrangement"
    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .name: "Name"
        case .newest: "Newest First"
        case .longest: "Longest First"
        case .unwatched: "Not Watched First"
        }
    }

    /// A part of the page: by date it has a heading, and otherwise there is only one.
    public struct Section: Sendable, Equatable, Identifiable {
        public let title: String?
        public var folders: [LibraryEntry]
        public var files: [LibraryEntry]
        public var id: String { title ?? "" }
    }

    /// Folders before files, as everywhere on the Mac. What has no date or length goes last, and equals by name.
    public func sorted(_ entries: [LibraryEntry], contents: [String: FolderContents],
                       name: (LibraryEntry) -> String) -> [LibraryEntry] {
        let keyed = entries.map { (entry: $0, name: name($0), weight: weight($0, contents[$0.id])) }
        return keyed.sorted { a, b in
            if a.entry.item.isFolder != b.entry.item.isFolder { return a.entry.item.isFolder }
            if a.weight != b.weight { return a.weight > b.weight }
            return a.name.localizedStandardCompare(b.name) == .orderedAscending
        }.map(\.entry)
    }

    private func weight(_ entry: LibraryEntry, _ held: FolderContents?) -> Double {
        switch self {
        case .name: 0
        case .newest: Self.added(entry, held)?.timeIntervalSince1970 ?? 0
        case .longest: held?.seconds ?? entry.item.runtimeSeconds ?? 0
        case .unwatched: (held.map { $0.videos > 0 && $0.watched == $0.videos } ?? entry.isPlayed) ? 0 : 1
        }
    }

    /// A folder is as new as the newest video in it.
    public static func added(_ entry: LibraryEntry, _ held: FolderContents?) -> Date? {
        entry.item.isFolder ? held?.newest : entry.item.dateCreated
    }

    /// `sorted`: what `sorted(…)` gave.
    public func sections(_ sorted: [LibraryEntry], contents: [String: FolderContents],
                         now: Date = Date(), calendar: Calendar = .current) -> [Section] {
        guard self == .newest else {
            return [Section(title: nil, folders: sorted.filter(\.item.isFolder), files: sorted.filter { !$0.item.isFolder })]
        }
        let dated = sorted.map { (entry: $0, date: Self.added($0, contents[$0.id])) }
            .sorted { $0.date ?? .distantPast > $1.date ?? .distantPast }
        var out: [Section] = []
        for (entry, date) in dated {
            let title = Self.heading(date, now: now, calendar: calendar)
            if out.last?.title != title { out.append(Section(title: title, folders: [], files: [])) }
            if entry.item.isFolder { out[out.count - 1].folders.append(entry) } else { out[out.count - 1].files.append(entry) }
        }
        return out
    }

    static func heading(_ date: Date?, now: Date, calendar: Calendar) -> String {
        guard let date else { return "No date" }
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: now)).day ?? 0
        if days < 7 { return "This week" }
        if calendar.isDate(date, equalTo: now, toGranularity: .month) { return "Earlier this month" }
        if days < 365 {
            return date.formatted(Date.FormatStyle(locale: Locale(identifier: "en_US"), calendar: calendar, timeZone: calendar.timeZone).month(.wide).year())
        }
        return String(calendar.component(.year, from: date))
    }
}

/// One stored text for every library: "id=choice" pairs. `@AppStorage` holds a value, not a dictionary.
public enum PerLibrary {
    public static func value<Choice: RawRepresentable<String>>(for libraryId: String, in stored: String) -> Choice? {
        for pair in stored.split(separator: ",") {
            let parts = pair.split(separator: "=", maxSplits: 1)
            if parts.count == 2, parts[0] == libraryId { return Choice(rawValue: String(parts[1])) }
        }
        return nil
    }

    /// Sorted, so that the text does not depend on which library was changed last.
    public static func setting(_ choice: some RawRepresentable<String>, for libraryId: String, in stored: String) -> String {
        let own = libraryId + "="
        var pairs: [String] = stored.split(separator: ",").map(String.init)
        pairs.removeAll { $0.hasPrefix(own) }
        pairs.append(own + choice.rawValue)
        return pairs.sorted().joined(separator: ",")
    }
}

/// How a folder is drawn in a folder library.
public enum FolderCover: String, CaseIterable, Sendable, Identifiable {
    case prints, square, wide

    public static let storageKey = "folderCovers"
    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .prints: "Show What’s Inside"
        case .square: "Plain, Square"
        case .wide: "Plain, Wide"
        }
    }
}
