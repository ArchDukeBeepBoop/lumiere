import Foundation

/// One thing Library Health looks for: what it is called, what it means, and what can be
/// done about it. The page, the search and the tests are all drawn from this list.
public struct HealthKind: Sendable, Identifiable, Equatable {
    /// The server's name for it.
    public let id: String
    public let title: String
    /// What it means and what helps, in a sentence or two.
    public let meaning: String
    public let icon: String
    public let group: Group
    /// What one click does for all of it.
    public let mend: HealthMend?
    /// What each finding offers. The first is its button, the rest are in its menu.
    public let offers: [Offer]
    let words: String

    public enum Group: String, CaseIterable, Sendable {
        case first = "Look at these first"
        case mends = "Lumiere can mend these"
        case yours = "Yours to decide"
        case missing = "Not here yet"
    }

    public enum Offer: String, Sendable {
        case finder = "Show in Finder", trash = "Move to Trash…", hide = "Hide from Shelves"
        case identify = "Identify…", useOrder = "Use This Order", moveToSeason = "Move to Its Season"
        case findSeries = "Find Its Series…"
        /// One for each of its parts: the copies of a film, the collections it repeats, its seasons.
        case compare = "Compare…", hideCopy = "Hide This Copy", trashCopy = "Move Copy to Trash…", merge = "Merge", ignoreSeason = "Ignore Season"
    }

    init(_ id: String, _ title: String, icon: String, _ group: Group, mend: HealthMend? = nil,
         offers: [Offer] = [], words: String = "", _ meaning: String) {
        (self.id, self.title, self.icon, self.group) = (id, title, icon, group)
        (self.mend, self.offers, self.words, self.meaning) = (mend, offers, words, meaning)
    }
}

/// A repair that takes no choice from anyone: nothing is deleted, and what can be undone says so.
public enum HealthMend: String, CaseIterable, Sendable {
    // In the order they are run: the folders are read last, once the files are where they belong.
    case moveToSeasons, fileTitles, fillCollections, takeFrames, readFolders

    public var title: String {
        switch self {
        case .moveToSeasons: "Move Them to Their Seasons"
        case .fileTitles: "Use the Titles in Their Filenames"
        case .fillCollections: "Fill from the Movie Database"
        case .takeFrames: "Take a Frame from Each"
        case .readFolders: "Read the Folders Again"
        }
    }

    /// The same among other repairs, where "them" would be nobody.
    public var job: String {
        switch self {
        case .moveToSeasons: "Move episodes to their seasons"
        case .fileTitles: "Name episodes from their filenames"
        case .fillCollections: "Fill empty collections"
        case .takeFrames: "Take a frame where there is no picture"
        case .readFolders: "Read the folders again"
        }
    }

    public var says: String {
        switch self {
        case .moveToSeasons: "Moves each file, and its subtitles, into the season its name gives. Can be undone."
        case .fileTitles: "Names each episode from its own file. Can be undone."
        case .fillCollections: "Adds the films the movie database lists. Nothing is taken out."
        case .takeFrames: "Uses a picture from the video itself. A real poster replaces it when one is found."
        case .readFolders: "Looks through your folders and tidies what no longer matches them. Files are left alone."
        }
    }
}

public extension HealthKind {
    static let all: [HealthKind] = [
        .init("BackupUnusable", "Newest backup can’t be restored", icon: "externaldrive.badge.exclamationmark", .first, words: "restore safe",
              "Once a week Lumiere tries its newest backup, and this one did not open. The next backup is tried again."),
        .init("LibraryShrank", "Library shrank overnight", icon: "arrow.down.right.circle", .first, words: "lost gone fewer watched",
              "Much less is in the library, or marked watched, than the night before. If that was not you, restore a backup."),
        .init("PrivateNames", "Names from private libraries found outside them", icon: "eye.trianglebadge.exclamationmark", .first, words: "leak privacy log",
              "Lumiere looks once a day, and says how many and where, never which. Those in a log are written over."),
        .init("Unreadable", "Files that could not be read", icon: "xmark.octagon", .first, offers: [.finder, .hide, .trash], words: "broken corrupt empty damaged play",
              "Nothing in these can be played, so they have to be downloaded again. Hidden, they stay off your shelves until then."),
        .init("Incomplete", "Videos that are not all there", icon: "exclamationmark.triangle", .first, offers: [.finder, .hide, .trash], words: "broken partial download cut holes unfinished damaged",
              "Part of the file was never written, usually a download that stopped. It may play, but it stops or skips."),

        .init("MisfiledEpisodes", "Episodes in the wrong season folder", icon: "folder.badge.questionmark", .mends, mend: .moveToSeasons, offers: [.moveToSeason, .finder], words: "move misplaced",
              "The file’s name gives one season and its folder another."),
        .init("UnnamedEpisodes", "Episodes named after their file", icon: "character.cursor.ibeam", .mends, mend: .fileTitles, offers: [.finder], words: "title rename unnamed",
              "No listing was found for these, so they show a filename."),
        .init("MissingArtwork", "Files with no picture", icon: "photo.badge.exclamationmark", .mends, mend: .takeFrames, offers: [.finder], words: "blank poster thumbnail",
              "These are drawn as an empty card."),
        .init("EmptyCollections", "Collections with nothing in them", icon: "rectangle.stack.badge.plus", .mends, mend: .fillCollections, offers: [.findSeries], words: "fill",
              "A collection whose films were never found. If the movie database has no match, choose its series yourself."),
        .init("EmptySeries", "Shows with no episodes", icon: "tv.slash", .mends, mend: .readFolders, offers: [.finder, .identify], words: "hollow blank",
              "A poster that opens on nothing. Reading the folders again removes it, or finds its episodes."),
        .init("UnlistedEpisodes", "Episodes no page would list", icon: "eye.slash", .mends, mend: .readFolders, offers: [.finder], words: "hidden season lost",
              "These are in no season, so no show lists them."),

        .init("MismatchedShows", "Shows matched to the wrong entry", icon: "person.fill.questionmark", .yours, offers: [.identify], words: "wrong name identify",
              "Most of the episode names in these files belong to another show. Identify gives it the right one."),
        .init("OrderSuggestions", "Shows that fit another episode order", icon: "list.number", .yours, offers: [.useOrder], words: "dvd absolute numbering",
              "Your folders follow a different order from the usual one. Using it renames the episodes to match."),
        .init("DuplicateFilms", "Films in more than one file", icon: "film.stack", .yours, offers: [.compare, .hideCopy, .finder], words: "duplicate copy twice space compare",
              "Two versions, or one that never replaced the other. Hiding one deletes nothing."),
        .init("DuplicateEpisodes", "Episodes in more than one release", icon: "rectangle.on.rectangle", .yours, offers: [.compare, .finder], words: "duplicate copy twice space compare version quality",
              "One episode in two different files. Compare them, and a whole season can be settled at once."),
        .init("DuplicateCopies", "Videos stored twice", icon: "doc.on.doc", .yours, offers: [.compare, .trashCopy], words: "copy duplicate space identical",
              "The same size to the byte and the same length. Either can go to the Trash, and the other stays."),
        .init("DuplicateCollections", "Collections that repeat another", icon: "square.on.square", .yours, offers: [.merge], words: "duplicate merge twice",
              "All of its titles are in a larger one, or the two share a name. Merging keeps every title."),
        .init("CollectionsWithGoneTitles", "Collections holding titles that are gone", icon: "rectangle.stack.badge.minus", .yours, words: "removed",
              "A title was removed since. It goes back in its place by itself if the file returns."),
        .init("UnplacedFiles", "Files in a TV library under no show", icon: "questionmark.folder", .yours, offers: [.finder], words: "video stray",
              "No show could be read from the folder’s name. Renaming the folder after its show is usually enough."),
        .init("UnplacedExtras", "Extras no title can claim", icon: "paperclip", .yours, offers: [.finder], words: "bonus featurette opening",
              "These sit outside every show’s folder, so no page lists them. Move them beside their show or film."),

        .init("MissingEpisodes", "Episodes missing from a season", icon: "calendar.badge.exclamationmark", .missing, offers: [.finder, .ignoreSeason], words: "gap hole aired new",
              "Gaps in the numbers you have, and episodes that have aired since the last one here."),
    ]

    private static let byId = Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0) })

    /// A kind from a server newer than this app is still shown, and can still be ignored.
    static func named(_ id: String) -> HealthKind {
        byId[id] ?? HealthKind(id, id.unspaced, icon: "exclamationmark.circle", .yours, "This Lumiere does not know this one yet. Update it to see more.")
    }
}

private extension String {
    /// "BlankShows" as "Blank shows".
    var unspaced: String {
        let spaced = reduce(into: "") { text, letter in
            if letter.isUppercase, !text.isEmpty { text += " " + letter.lowercased() } else { text.append(letter) }
        }
        return spaced
    }
}
