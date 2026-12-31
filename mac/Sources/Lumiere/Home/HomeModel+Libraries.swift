import Foundation
import LumiereKit

/// One library card on the home screen.
///
/// The sibling of `GenreCardItem`, and built the same way for the same reason:
/// the card carries the artwork it will draw rather than a library id it would
/// have to resolve on appearance. A card that fetched when it appeared would fire
/// a query per tile every time the row scrolled back, and the whole point of
/// building these alongside the shelves is that the home screen queries once.
struct LibraryCardItem: Identifiable, Hashable {
    /// Kept whole rather than reduced to an id and a name: opening a library needs
    /// the record — the shell decides between the grid, the folder browser and the
    /// live server browser from `collectionType` — and it is the same value the
    /// sidebar row hands over, which is what keeps the two routes identical.
    let library: LibraryRecord
    /// How many titles the local cache holds for this library. Zero is a real
    /// answer for music and playlists, which are never synced; see `subtitle`.
    let count: Int
    /// The titles the card's artwork is drawn from, newest first.
    let artwork: [LibraryEntry]

    var id: String { library.id }
    var name: String { library.name }

    /// The card's second line.
    ///
    /// Music and playlist libraries are deliberately never synced — recursing one
    /// pulls every track — so their cached count is zero for a library that may
    /// hold ten thousand songs. Printing "0 titles" there would be a lie the user
    /// can see through, so those cards say what they are instead.
    var subtitle: String {
        if count > 0 { return "\(count) titles" }
        return library.holdsPlayableVideo
            ? "Browse"
            : LibraryGlyph.label(for: library.collectionType)
    }
}

/// What a library looks and reads like, by what Jellyfin says it holds.
///
/// One switch rather than two. The sidebar had this mapping inline; the library
/// cards need the same glyph for the same library, and two copies of a lookup
/// like this is how the sidebar and the home screen end up disagreeing about
/// what a collection is.
enum LibraryGlyph {

    static func name(for collectionType: String?) -> String {
        switch collectionType {
        case "movies": return "film"
        case "tvshows": return "tv"
        case "music": return "music.note"
        case "musicvideos": return "music.note.tv"
        case "playlists": return "music.note.list"
        case "boxsets": return "square.stack"
        case "homevideos": return "video"
        case "books": return "book"
        case "photos": return "photo"
        default: return "folder"
        }
    }

    /// A human name for the kind, used where a count would be misleading.
    static func label(for collectionType: String?) -> String {
        switch collectionType {
        case "music": return "Music"
        case "musicvideos": return "Music videos"
        case "playlists": return "Playlists"
        case "boxsets": return "Collections"
        case "photos": return "Photos"
        case "books": return "Books"
        default: return "Browse"
        }
    }
}

extension HomeModel {

    /// How many candidate titles a card keeps for its artwork.
    ///
    /// The card draws one image. The extras exist because a title often has no
    /// poster of its own — common on anime and on the loose folders Jellyfin
    /// never identified — and a blank card is worse than a card showing the next
    /// candidate down. Eight rather than four, because the best-rated title in a
    /// library is more likely than the newest to be an old one whose artwork
    /// nobody ever scraped.
    nonisolated static let libraryCardArtworkDepth = 8

    /// Builds the library row.
    ///
    /// Every library gets a card, including the ones with no shelf below them.
    /// That is the difference between this and `libraryShelves`, which drops empty
    /// libraries because a titled row over nothing reads as a failed load: this
    /// row is *navigation*, and a library missing from it is a library you can no
    /// longer reach now that the sidebar starts hidden.
    ///
    /// Two queries per library: how much is in it, and what best represents it.
    func loadLibraryCards(libraries: [LibraryRecord], generation: Int) async {
        let repository = self.repository
        let read = await libraries.sideBySide { await Self.card(for: $0, repository: repository) }
        // After the reads, so a superseded load cannot repaint the row.
        guard isCurrent(generation) else { return }
        show(\.libraryCards, zip(libraries, read).map { library, card in
            // No answer keeps the card that is there: it is how a library is reached.
            let card = card ?? libraryCards.first { $0.id == library.id }
                ?? LibraryCardItem(library: library, count: 0, artwork: [])
            return withMusicPicture(card)
        })
    }

    /// nil when the cache gave no answer.
    nonisolated private static func card(
        for library: LibraryRecord, repository: LibraryRepository
    ) async -> LibraryCardItem? {
        guard let count = try? await repository.count(
            types: LibraryRepository.topLevelTypes, libraryId: library.id
        ) else { return nil }

        // The best-rated titles, not the newest.
        //
        // The card used to take whatever the library's own shelf had at the
        // front, which is the most recently added thing — so the picture for
        // "Anime" changed every time anything was added, and what it changed
        // to was as likely to be a one-episode oddity as anything worth
        // representing a library by. Rating is both a better answer and a
        // stable one: it is a statement about the library rather than about
        // last week.
        //
        // Descending community rating, which the grid's own "Rating" sort
        // uses, so the card shows what that page would put first.
        var artwork = (try? await repository.entries(
            types: LibraryRepository.topLevelTypes,
            sort: .rating, descending: true, libraryId: library.id,
            limit: libraryCardArtworkDepth,
            // The Top 10 row's own correction, for the same reason and with
            // the same trade — see `HomeModel.settlingPeriod`. Jellyfin
            // carries no vote count, so a title rated 10.0 by three people
            // outranks one rated 8.7 by forty thousand. Unfiltered, this
            // picked "Gigantic Formula" to stand for a library holding
            // Frieren, and "Lessons Learned" to stand for one holding
            // Breaking Bad.
            releasedBefore: Date().addingTimeInterval(-settlingPeriod)
        )) ?? []
        if artwork.isEmpty {
            // A folder library — loose video files rather than films or
            // series — has nothing the type filter above matches, and nothing
            // carries a rating either. Newest is the only order left.
            artwork = (try? await repository.entries(
                sort: .dateAdded, descending: true, libraryId: library.id,
                limit: libraryCardArtworkDepth
            )) ?? []
        }
        return LibraryCardItem(library: library, count: count, artwork: artwork)
    }

    /// Music is never synced, so the cache has nothing to show: a random album
    /// or artist instead, chosen once per launch so the card does not change
    /// under you each time Home refreshes.
    ///
    /// Never awaited: a request in the middle of a rebuild was overtaken by the
    /// next one every time, and the card went missing with it. The card is drawn
    /// now and its picture patched in.
    private func withMusicPicture(_ card: LibraryCardItem) -> LibraryCardItem {
        guard card.artwork.isEmpty, card.library.collectionType == "music" else { return card }
        guard let chosen = Self.musicCardArt[card.id] else {
            fetchMusicCardArt(for: card.library)
            return card
        }
        return LibraryCardItem(library: card.library, count: card.count, artwork: chosen)
    }
}

extension HomeModel {
    /// The music cards' pictures for this launch. See `loadLibraryCards`.
    @MainActor static var musicCardArt: [String: [LibraryEntry]] = [:]
    /// When each music card last asked and found nothing, so an empty answer
    /// is asked again after a while rather than on every rebuild.
    @MainActor static var musicCardAsked: [String: Date] = [:]

    /// Asks for the music card's picture once, then patches it into the row.
    func fetchMusicCardArt(for library: LibraryRecord) {
        if let asked = Self.musicCardAsked[library.id], Date().timeIntervalSince(asked) < 600 { return }
        Self.musicCardAsked[library.id] = Date()
        let repository = self.repository
        Task { [weak self] in
            let art = await repository.randomMusicArtwork(libraryId: library.id)
            guard let self, !art.isEmpty else { return }
            Self.musicCardArt[library.id] = art
            if let index = self.libraryCards.firstIndex(where: { $0.id == library.id }) {
                let card = self.libraryCards[index]
                self.libraryCards[index] = LibraryCardItem(library: card.library, count: card.count, artwork: art)
            }
        }
    }
}
