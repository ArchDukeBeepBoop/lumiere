import Foundation
import LumiereKit

/// Updating one card at once, ahead of the full reload.
///
/// A tick on an episode rebuilt the whole home screen — every shelf, with
/// Next Up a server round trip of up to four seconds — after a settle delay,
/// and restarted that rebuild for each of the several announcements one tick
/// makes (the write, the database watcher, the server's confirmation). The card
/// you had just ticked changed only when the last rebuild landed. Now the card
/// is re-read from the cache and swapped in place the moment the write is
/// announced; the full reload still follows, for what really moves shelves —
/// an episode leaving Continue Watching, the next one entering Next Up.
@MainActor
extension HomeModel {

    /// Re-reads one item and replaces it wherever the home screen shows it.
    func patch(itemId: String, since: Date = Date()) async {
        guard let fresh = try? await repository.entry(id: itemId) else { return }
        defer {
            // The number the user feels: from the change being announced to
            // the card showing it. Read by Scripts/timings.sh.
            Diagnostics.log(String(format: "[home] card updated %.0f ms after the change",
                                   Date().timeIntervalSince(since) * 1000))
        }
        func swap(_ list: inout [LibraryEntry]) { InPlace.swap(fresh, in: &list) }
        swap(&resume)
        swap(&leftAWhile)
        swap(&recentlyAdded)
        swap(&nextUp)
        swap(&finishSeason)
        swap(&forgotten)
        swap(&continueSeries)
        swap(&spotlight)
        swap(&wallEntries)
        for i in libraryShelves.indices {
            swap(&libraryShelves[i].entries)
        }
        swap(&topFilms)
        swap(&topSeries)
        swap(&topAnime)
    }

    /// Continue Watching as read. In the room, split by the days chosen in
    /// Settings: what was played lately stays on top, the rest moves beneath.
    func takeResume(_ fresh: [LibraryEntry]) {
        let parts = StaleResume.split(fresh, days: inRoom ? Preference.roomStaleDays.value : 0)
        show(\.resume, parts.current)
        show(\.leftAWhile, parts.older)
    }

    // MARK: - Next Up, remembered

    /// Next Up is the one home row that waits on the server — up to four
    /// seconds — so on launch it was the row that arrived last, after the
    /// others had settled. The last answer is kept as ids and shown from the
    /// cache at once; the server's reply replaces it when it comes.
    private static let rememberedNextUpKey = "rememberedNextUp"

    /// The server's answer, or nil when it gave none in time.
    ///
    /// No answer is not an empty answer. Replacing the list with nothing on a
    /// timeout is what left Up Next showing one title some of the time — the
    /// film "Continue the Series" adds — while a reload a minute later, with the
    /// server less busy, showed the whole row again. The last good list stays
    /// until the server says otherwise.
    func takeNextUp(_ fresh: [LibraryEntry]?) {
        guard let fresh else {
            Diagnostics.log("[home] Next Up: no answer in time — keeping the last \(nextUp.count)")
            if nextUp.isEmpty { showRememberedNextUp() }
            return
        }
        show(\.nextUp, fresh)
    }

    func rememberNextUp() {
        // Never the room's: the saved copy is redrawn on whichever Home opens
        // next, and that was how the room's titles appeared outside it.
        guard !nextUp.isEmpty, !inRoom else { return }
        UserDefaults.standard.set(nextUp.map(\.id), forKey: Self.rememberedNextUpKey)
    }

    func showRememberedNextUp() {
        guard !inRoom, let ids = UserDefaults.standard.stringArray(forKey: Self.rememberedNextUpKey),
              !ids.isEmpty else { return }
        Task { @MainActor [weak self] in
            // Only while the database answers for the regular room, and through
            // `visible`: the ids are the regular room's. See `RoomScope`.
            guard let self, self.nextUp.isEmpty, !self.inRoom,
                  RoomScope.matches(inRoom: false, databaseRoom: await self.repository.roomLibraryIds),
                  let read = try? await self.repository.entriesById(ids) else { return }
            let entries = await self.repository.visible(read)
            guard !self.inRoom else { return }
            // In the remembered order, and never over a real answer that
            // arrived while this was reading.
            let byId = Dictionary(uniqueKeysWithValues: entries.map { ($0.id, $0) })
            let ordered = ids.compactMap { byId[$0] }.filter { !$0.isPlayed }
            if self.nextUp.isEmpty { self.nextUp = ordered }
        }
    }

    /// Entering or leaving the Private Room: what is on screen belongs to the
    /// room just left, so it goes at once rather than for the second or two
    /// the new rows take — and any load still running for that room is
    /// abandoned, so it cannot land after the door has closed.
    func clearForRoomChange(inRoom: Bool) {
        self.inRoom = inRoom
        generation += 1
        wallPass += 1; isLoadingMore = false
        resume = []; leftAWhile = []; recentlyAdded = []; finishSeason = []; forgotten = []
        continueSeries = []; libraryShelves = []; becauseYouWatched = nil
        wallEntries = []; wallTotal = 0; spotlight = []; spotlightReasons = [:]
        topFilms = []; topSeries = []; topAnime = []
        libraryCards = []; genreCards = []
        newEpisodeIds = []
        nextUp = []
    }
}
