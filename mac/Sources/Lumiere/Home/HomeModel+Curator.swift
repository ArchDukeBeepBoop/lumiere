import Foundation
import LumiereKit

/// The curator's notes for Home (IDENTITY.md §4). The sentences are
/// `CuratorNote`'s; this only says which shelf gets which, and keeps them all
/// silent in the private room.
extension HomeModel {
    var voiced: Bool { !inRoom && Preference.curatorNotes.value }

    /// Under the hero: new episodes of what you follow, the next film of a series.
    var heroNote: String? {
        CuratorNote.hero(newEpisodes: newEpisodeIds.count, nextFilm: continueSeries.first?.item.name, voiced: voiced)
    }

    /// Beside a shelf's header, or nil — most shelves, most days.
    func note(for section: HomeSection) -> String? {
        switch section {
        case .continueWatching: return CuratorNote.resume(resume, now: Date(), voiced: voiced)
        case .nextUp: return CuratorNote.nextUp(nextUpEntries, newIds: newEpisodeIds, voiced: voiced)
        case .recentlyAdded: return CuratorNote.arrivals(recentlyAddedShown, now: Date(), voiced: voiced)
        case .latest(let id):
            let entries = libraryShelves.first { $0.library.id == id }?.entries ?? []
            return CuratorNote.arrivals(entries, now: Date(), voiced: voiced)
        default: return nil
        }
    }
}
