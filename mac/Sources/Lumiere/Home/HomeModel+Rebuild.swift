import Foundation
import LumiereKit

/// The home screen's shelves, read side by side.
///
/// They were read one after another — resume, then finish-the-season, then
/// forgotten, the latest rows, the library cards, the spotlight, the genres and
/// the Top 10 — though none needs another's answer. Measured on a copy of the
/// real cache (2026-12-04, `HomeProfileTests`): 0.8 s in turn against 0.33 s
/// together, on a pool with four readers. The app logged 1.5–2.5 s a rebuild,
/// and 7 s while the server was sending changes.
extension HomeModel {

    func rebuild(libraries: [LibraryRecord], layout: HomeLayout, hidden: Set<String>, generation: Int) async {
        let repository = self.repository
        // Never a pass whose reads would answer for the other room: dropped, and
        // the refresh that follows the switch reads again. See `RoomScope`.
        guard RoomScope.matches(inRoom: inRoom, databaseRoom: await repository.roomLibraryIds) else {
            Diagnostics.log("[home] the database answers for the other room — this pass is dropped")
            return
        }

        // Next Up is the one shelf asked of the server, because "next" depends
        // on watch state across every device. Started first and never awaited:
        // it fills in when it lands, behind the generation guard, bounded at four
        // seconds so a sleeping server cannot hold the screen.
        let nextUpTask = Task { [hidden] () -> [LibraryEntry]? in  // nil: no answer. See `takeNextUp`.
            await Timeout.run(seconds: 4) { try? await repository.nextUpEntries(limit: Self.nextUpLength) }?
                .filter { !hidden.contains($0.id) }
        }
        Task { [weak self] in
            let freshNextUp = await nextUpTask.value
            guard let self, self.isCurrent(generation) else { return }
            self.takeNextUp(freshNextUp)
        }

        // The local shelves, all at once. A failed read keeps its shelf: no
        // answer is not nothing.
        async let resumeRead = repository.resumeEntries(limit: Self.resumeLength)
        async let finishRead = repository.nearlyFinishedSeries()
        async let forgottenRead = repository.forgottenEntries()
        async let shelvesRead = Self.latestShelves(libraries: libraries, repository: repository, hidden: hidden)

        let freshResume = (try? await resumeRead)?.filter { !hidden.contains($0.id) }
        let freshFinish = (try? await finishRead)?.filter { !hidden.contains($0.id) } ?? finishSeason
        let freshForgotten = ((try? await forgottenRead) ?? forgotten)
            // Never both. Something on Finish the Season is a show you are close
            // to done with; calling it forgotten in the next breath is the app
            // disagreeing with itself on one screen.
            .filter { entry in !hidden.contains(entry.id) && !freshFinish.contains { $0.id == entry.id } }
        let shelves = await shelvesRead
        guard isCurrent(generation) else { return }
        if let freshResume { takeResume(freshResume) }
        finishSeason = freshFinish
        forgotten = freshForgotten
        libraryShelves = shelves
        Task { await loadContinueSeries(hidden: hidden, generation: generation); await loadBecauseYouWatched(generation: generation) }

        // Only where something draws it: the Hero layout, and the spotlight's
        // fallback on a library too thin to feature. Classic says the same with
        // its Latest rows, so the whole-library read is skipped there.
        if layout == .hero || heroEntries.isEmpty {
            let freshLatest = await latestTiles(
                libraryId: nil, hidden: hidden,
                excludingLibraries: Self.recentlyAddedExclusions(libraries: libraries, privateIds: privateLibraryIds)
            )
            guard isCurrent(generation) else { return }
            recentlyAdded = freshLatest
        } else {
            recentlyAdded = []
        }

        // Cards, spotlight, genres and the Top 10: independent of one another,
        // so together. The cards still come after the shelves, whose entries they
        // reuse for artwork.
        async let cards: Void = loadLibraryCards(libraries: libraries, generation: generation)
        async let spotlightRead: Void = loadSpotlight(libraries: libraries, hidden: hidden, generation: generation)
        async let genresRead: Void = loadGenres(generation: generation)
        async let topRead: Void = loadTop(generation: generation, libraries: libraries)
        _ = await (cards, spotlightRead, genresRead, topRead)
        guard isCurrent(generation) else { return }
        // Only the layout that draws it: the compact poster wall.
        if layout == .compact {
            await loadWall(reset: true)
        }
    }
}
