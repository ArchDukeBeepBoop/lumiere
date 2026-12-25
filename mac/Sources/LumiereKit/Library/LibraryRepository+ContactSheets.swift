import Foundation
import GRDB

public extension LibraryRepository {
    /// Every named show's sheet, from the cache in one read. Specials and bonus
    /// material stay out, and `visible` applies, as for any list kept by id.
    func contactSheets(showIds: [String]) async throws -> [String: ContactSheet] {
        guard !showIds.isEmpty else { return [:] }
        let read: [LibraryEntry] = try await database.writer.read { [visibleServerIds] db in
            let request = ItemRecord
                .filter(showIds.contains(Column("seriesId")))
                .filter(Column("type") == JellyfinItem.ItemType.episode.rawValue)
                .filter(visibleServerIds.contains(Column("serverId")))
                .filter(Column("extraType") == nil)
                .filter(Column("parentIndexNumber") == nil || Column("parentIndexNumber") != 0)
                .including(optional: ItemRecord.userDataAssociation)
            return try LibraryEntry.fetchAll(db, request)
        }
        let byFilename = Preference.episodesFollowFilename.value
        return Dictionary(grouping: await visible(read)) { $0.item.seriesId ?? "" }.mapValues { episodes in
            let seasons = Dictionary(grouping: episodes) { $0.item.parentIndexNumber ?? 1 }
            return ContactSheet(episodes: seasons.keys.sorted().flatMap {
                (seasons[$0] ?? []).orderedAsEpisodes(byFilename: byFilename)
            })
        }
    }
}
