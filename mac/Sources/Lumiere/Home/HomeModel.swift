import Foundation
import Observation
import LumiereKit

/// Loads what the home screen shows. Both layouts read the same data, so
/// switching between them costs nothing and never refetches.
@MainActor
@Observable
final class HomeModel {
    var resume: [LibraryEntry] = []
    /// In the room, Continue Watching's titles not played for a while, drawn
    /// beneath it as "Left a while ago". See `StaleResume`, `takeResume`.
    var leftAWhile: [LibraryEntry] = []
    var recentlyAdded: [LibraryEntry] = []
    var nextUp: [LibraryEntry] = [] { didSet { rememberNextUp() } }
    /// Series with a few episodes to go. See `nearlyFinishedSeries`.
    var finishSeason: [LibraryEntry] = []
    var forgotten: [LibraryEntry] = []  // Started long ago, never resumed.
    var newEpisodeIds: Set<String> = []  // See HomeModel+Series.swift.
    var continueSeries: [LibraryEntry] = []  // See HomeModel+Series.swift.
    var libraryShelves: [(library: LibraryRecord, entries: [LibraryEntry])] = []
    var becauseYouWatched: (title: String, entries: [LibraryEntry])?  // See HomeModel+Because.swift.
    /// Filled from HomeModel+Wall.swift, hence not `private(set)`.
    var wallEntries: [LibraryEntry] = []
    var wallTotal = 0
    private(set) var isLoading = true
    /// The genre row. Not `private(set)`, because Swift's `private` is file-scoped
    /// and the loader that fills it lives in HomeModel+Genres.swift.
    var genreCards: [GenreCardItem] = []
    /// The library row — one card per library, and the home screen's replacement
    /// for the sidebar. Not `private(set)` for the same reason: it is filled from
    /// HomeModel+Libraries.swift.
    var libraryCards: [LibraryCardItem] = []
    /// What the hero cycles through. Not `private(set)` for the same reason as the
    /// two rows above: it is filled from HomeModel+Spotlight.swift.
    var spotlight: [LibraryEntry] = []
    /// item id → the sentence under its title. Only the entries that earned one
    /// appear here; see `SpotlightReason`.
    var spotlightReasons: [String: String] = [:]
    /// Whether `loadSpotlight` has finished. See `heroEntries`.
    var didLoadSpotlight = false

    /// The two Top 10 rows, and where in the pool they currently sit.
    var topFilms: [LibraryEntry] = []
    var topSeries: [LibraryEntry] = []
    var topAnime: [LibraryEntry] = []
    /// Where each Top 10 row sits in its pool. One per row, not one shared: a press
    /// on Films must not move Series and Anime with it.
    var topOffsets: [LibraryKinds.Kind: Int] = [:]
    /// Libraries kept out of the charts whatever the privacy toggle says. See
    /// `LibraryKinds.libraryIds`.
    var privateLibraryIds: Set<String> = []; var inRoom = false  // See `clearForRoomChange`.

    /// Which `load` owns the screen.
    ///
    /// Twenty-one call sites reload the home screen — a sync finishing, a library
    /// list changing, a sheet closing, the window regaining focus — and several of
    /// them fire together. Without this two passes interleave their assignments,
    /// so the shelves can end up describing two different moments, and the first to
    /// finish clears `isLoading` while the second is still working. Every write
    /// below is gated on still being the newest caller.
    /// Not private: the loaders split into HomeModel+Libraries/+Spotlight/+Genres
    /// have to check it before they assign, and Swift's `private` is file-scoped.
    var generation = 0

    /// Whether `generation` is still the newest load.
    ///
    /// Every check must sit *after* the await it guards, not before. Before is the
    /// mistake this whole mechanism was written with: the guard passed, the query
    /// then suspended for as long as it took, a newer load started and finished
    /// meanwhile, and the stale result was assigned anyway on resume. A guard before
    /// an await only rejects a load that was already superseded when it started —
    /// which is the half that costs nothing to get wrong.
    func isCurrent(_ generation: Int) -> Bool { generation == self.generation }

    /// Not `private`: the HomeModel+*.swift extensions query through it.
    let repository: LibraryRepository

    /// The compact wall pages as you scroll. Paging: HomeModel+Wall.swift.
    var wallOffset = 0
    let wallPageSize = 60
    var isLoadingMore = false
    /// Which read of the wall is the latest. See `loadWall`.
    var wallPass = 0

    /// What the last completed load covered, and when. See
    /// HomeModel+Coalescing.swift.
    var lastSignature = ""
    var lastCompletedAt: Date?
    /// The load currently running, if any. Cleared when it finishes.
    var inFlightSignature: String?
    /// Callers that asked for a load identical to the one already running, waiting
    /// for it rather than starting a second.
    ///
    /// They have to *wait* rather than return: `HomeView` sets `homeDidLoad` — what
    /// the launch screen is held back by — on the line after `await load(...)`, so a
    /// coalesced call that returned immediately lifted the launch screen before a
    /// single shelf had been filled. Skipping the duplicate work is right; skipping
    /// the wait was not.
    var loadWaiters: [CheckedContinuation<Void, Never>] = []

    /// What the last `load` was asked for, so `refresh` can repeat it.
    var lastLibraries: [LibraryRecord] = []
    var lastLayout: HomeLayout = .classic
    /// The latest named reload that arrived while one ran — with its own
    /// libraries and layout, so a room change is not rebuilt as the old room —
    /// run once when the running one ends.
    var pendingReload: (libraries: [LibraryRecord], layout: HomeLayout, reason: String)?
    /// Whether Home is on screen; set by `HomeView`. Off it, a change-driven
    /// refresh is noted in `missedRefresh` instead of run. See `refresh`.
    var isOnScreen = false
    var missedRefresh: String?

    /// Told the room at birth. A model made in the room — Home is rebuilt when
    /// the player closes — believed it was outside: it drew the regular room's
    /// remembered Next Up (97) and dropped every reload as answering for the
    /// other room, so the regular titles stayed (2026-12-08). No default.
    init(repository: LibraryRepository, inRoom: Bool) {
        self.repository = repository
        self.inRoom = inRoom
        showRememberedNextUp()   // HomeModel+Patch.swift
    }

    func load(
        libraries: [LibraryRecord],
        layout: HomeLayout = .classic,
        reason: String = "first load"
    ) async {
        let started = Date()
        // Two view triggers land at launch — `.task` when Home appears, and
        // `.onChange` when the cached libraries arrive a moment later — and which
        // order they come in depends on whether the library list beat the first
        // render. Neither can be removed: without the first, a server with no
        // libraries never sets `homeDidLoad` and the launch screen hangs; without
        // the second, Home stays empty until you navigate away and back.
        //
        // So the second one is dropped here instead, where both are visible. They
        // ran sequentially — 1.55s then 1.44s, identical counts — because the
        // generation guard only abandons a load that is still *running* when a newer
        // one starts, and these did not overlap.
        //
        // Only these two reasons coalesce. A sync, a star or a finished film must
        // always re-read, and those arrive named.
        let signature = libraries.map(\.id).joined(separator: ",") + "|\(layout)"
        if Self.lifecycleReasons.contains(reason) {
            // Already running. This is the case the first attempt missed: the two
            // triggers *overlap*, so a guard that compared against the last
            // completed load saw nothing at all — instrumenting it printed
            // `lastAt=nil` on the second call, because the first had not finished.
            //
            // The generation counter does stop the older pass, but only when it
            // reaches its next checkpoint, so it runs several queries first and
            // throws the answers away. Not starting is cheaper than abandoning.
            if signature == inFlightSignature {
                Diagnostics.log("[home] \(reason) — waiting on identical load in flight")
                await withCheckedContinuation { loadWaiters.append($0) }
                return
            }
            // Or just finished, for the runs where the two land sequentially
            // instead. Both orderings happen; which one depends on whether the
            // cached library list beat the first render.
            if signature == lastSignature, let done = lastCompletedAt,
               Date().timeIntervalSince(done) < Self.coalesceWindow {
                Diagnostics.log("[home] \(reason) — skipped, identical load just ran")
                return
            }
        }
        // A named reload while another runs waits for it and runs once after,
        // instead of starting over: changes arrive in bursts — a film's watch
        // state, then the server's confirmation, then its change feed — and each
        // restart threw the running pass away. One trailing pass still reads
        // after the last change. See `pendingReload`.
        if inFlightSignature != nil, !Self.lifecycleReasons.contains(reason) {
            pendingReload = (libraries, layout, reason)
            return
        }
        inFlightSignature = signature
        lastLibraries = libraries
        lastLayout = layout
        generation += 1
        let generation = generation
        isLoading = true
        // Only if nobody newer has started. Otherwise the older pass finishing
        // first would declare the screen loaded while the current one is still
        // filling it in.
        defer {
            // Released whether or not this pass is still the current one: either way
            // it is over, and a waiter left suspended is a launch screen that never
            // lifts.
            let waiting = loadWaiters
            loadWaiters = []
            waiting.forEach { $0.resume() }
            if inFlightSignature == signature { inFlightSignature = nil }

            if let pending = pendingReload {
                pendingReload = nil
                Task { [weak self] in
                    await self?.load(libraries: pending.libraries, layout: pending.layout, reason: pending.reason)
                }
            }
            if isCurrent(generation) {
                isLoading = false
                lastSignature = signature
                lastCompletedAt = Date()
                HomeTimings.record(reason: reason, seconds: Date().timeIntervalSince(started),
                                   rows: [resume.count, recentlyAdded.count, nextUp.count, libraryShelves.count])
            }
        }

        // Read once and applied to both shelves. These are the only two places an
        // item can be dismissed from, so filtering here rather than in the queries
        // keeps the repository unaware of a purely presentational choice.
        // Unreadable keeps the screen as it is: dismissed titles must not return.
        guard let hidden = try? await repository.hiddenShelfIds() else { return }

        // Every shelf, read side by side. See HomeModel+Rebuild.swift.
        await rebuild(libraries: libraries, layout: layout, hidden: hidden, generation: generation)
    }

    /// The compact layout's poster wall. Movies first, falling back to whatever
    /// the library holds when there are none.
}
