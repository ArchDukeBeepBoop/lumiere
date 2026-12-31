import Foundation
import LumiereKit

/// Shows whose next episodes are always on this Mac. See `KeptShow`.
extension AppModel {

    /// Set by hand, from a show's menu or its place on the Downloaded page.
    func keepReady(_ entry: LibraryEntry, _ count: Int) async {
        guard count == 0 || !isOffline else { return refuseOffline("Keeping episodes ready") }
        let had = KeptShows.all().first { $0.id == entry.id }
        KeptShows.keep(KeptShow(id: entry.id, count: count, saved: had?.saved ?? []))
        guard count > 0 else { return report("\(entry.item.name) is no longer kept ready. What is here stays.", actionTitle: "") }
        report("The next \(count) episodes of \(entry.item.name) stay on this Mac.", actionTitle: "")
        await topUpKept(only: entry.id)
    }

    /// Brings the kept shows of the room that is open up to their next episodes. Waits while anything plays.
    func topUpKept(only id: String? = nil) async {
        guard !isDemo, !isOffline, id != nil || !isPresentingMedia, let client, let downloads else { return }
        for show in KeptShows.all() where id == nil || show.id == id {
            // No answer is not "nothing is next".
            guard let episodes = try? await client.episodes(seriesId: show.id) else { continue }
            let here = Set(((try? await downloads.records()) ?? []).map(\.itemId))
            let plan = show.plan(episodes, here: here)
            // Changed or stopped while the server was asked: that choice wins.
            guard KeptShows.count(show.id) == show.count else { continue }
            var kept = show
            for episode in plan.drop {
                await removeDownload(itemId: episode)
                kept.saved.remove(episode)
            }
            for episode in plan.fetch {
                await download(itemId: episode)
                kept.saved.insert(episode)
            }
            if kept != show { KeptShows.keep(kept) }
        }
    }

    /// Downloads whose files are gone: fetched once more, or taken off the list.
    func fetchAgain(_ ids: [String]) async {
        guard !isOffline else { return refuseOffline("Downloading") }
        for id in ids {
            await removeDownload(itemId: id)
            await download(itemId: id)
        }
    }
}
