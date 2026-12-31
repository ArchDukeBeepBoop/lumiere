import SwiftUI
import LumiereKit

/// The home screen, in both layouts.
///
/// One model feeds both, so the setting switches instantly and never refetches.
struct HomeView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    let capabilities: SystemCapabilities
    let layout: HomeLayout
    let libraries: [LibraryRecord]
    var app: AppModel?
    let serverName: String
    let onOpenLibrary: (LibraryRecord) -> Void
    /// "See All" on a Latest shelf: the fifty most recent, not the whole library.
    let onSeeAllLatest: (LibraryRecord) -> Void
    /// The whole unfinished list. The shelf shows a row of it.
    let onSeeAllResume: () -> Void
    /// See All on the Forgotten shelf. Optional with a no-op default so the
    /// previews and the compact layout, which does not draw that shelf, need
    /// not supply one.
    var onSeeAllForgotten: () -> Void = {}
    let onSeeAllNextUp: () -> Void
    var onSeeAllCollections: () -> Void = {}

    // The compact layout had no right-click menu anywhere — neither the poster wall
    // nor the continue rows passed `metadata:`, so choosing Compact in Settings
    // silently removed favourite, edit, refresh, hide and add-to-collection from
    // the entire home screen. Hero had this same regression once and was fixed;
    // Compact was never brought along.
    /// The collection a deletion has been asked for, held while it is confirmed.
    @State private var deleteCollectionTarget: LibraryEntry?
    /// The shared menu's state. See `EntryActionState`.
    @State private var entryState = EntryActionState()

    @State private var model: HomeModel?
    /// Bumped by every menu command that changes a title, so the room's Home,
    /// which reads its own wall, re-reads it too. See `RoomHomeView.reloadToken`.
    @State private var roomReload = 0

    private var entryContext: EntryActionContext {
        EntryActionContext(
            app: app,
            repository: repository,
            refreshRow: { id in
                roomReload += 1
                // The card in place; see `InPlace`.
                await model?.patch(itemId: id)
            }
        )
    }

    /// The same menu the other two layouts offer.
    ///
    /// Compact is the layout that has historically been left behind when a
    /// command was added — which is an argument for it not having a copy of the
    /// menu at all. See `EntryActionExtras`.
    private func shelfActions(for entry: LibraryEntry) -> MetadataActions? {
        entryState.actions(
            for: entry,
            in: entryContext,
            extras: EntryActionExtras(
                hideFromShelves: { id in await app?.hideFromShelves(itemId: id) },
                deleteCollection: { deleteCollectionTarget = $0 }
            )
        )
    }

    @AppStorage(Preference.roomLook.name) private var roomLook = Preference.roomLook.defaultValue

    private struct Reading: Equatable {
        let token: UInt64
        let repository: ObjectIdentifier
    }

    var body: some View {
        Group {
            if let app, RoomLook.usesRoomHome(inRoom: app.isShowingPrivateLibraries,
                                              look: RoomLook(rawValue: roomLook) ?? .discreet) {
                RoomHomeView(repository: repository, pipeline: pipeline, serverURL: serverURL, app: app,
                             reloadToken: roomReload, actions: { shelfActions(for: $0) })
            } else if let model {
                // `isLoading` last: read first, every rebuild redrew the whole page twice.
                if model.resume.isEmpty && model.recentlyAdded.isEmpty && model.isLoading {
                    loadingOrEmpty
                } else {
                    switch layout {
                    case .classic:
                        ClassicHomeView(
                            model: model,
                            pipeline: pipeline,
                            serverURL: serverURL,
                            serverName: serverName,
                            libraries: libraries,
                            capabilities: capabilities,
                            app: app,
                            onOpenLibrary: onOpenLibrary,
                            onSeeAllLatest: onSeeAllLatest,
                            onSeeAllResume: onSeeAllResume,
                            onSeeAllForgotten: onSeeAllForgotten,
                            onSeeAllNextUp: onSeeAllNextUp,
                            onSeeAllCollections: onSeeAllCollections,
                            repository: repository
                        )
                    case .hero:
                        HeroHomeView(
                            model: model,
                            pipeline: pipeline,
                            serverURL: serverURL,
                            capabilities: capabilities,
                            onOpenLibrary: onOpenLibrary,
                            onSeeAllLatest: onSeeAllLatest,
                            onSeeAllResume: onSeeAllResume,
                            onSeeAllForgotten: onSeeAllForgotten,
                            onSeeAllNextUp: onSeeAllNextUp,
                            onSeeAllCollections: onSeeAllCollections,
                            shelfLibraries: libraries,
                            app: app,
                            repository: repository
                        )
                    case .compact:
                        CompactHomeView(
                            model: model,
                            pipeline: pipeline,
                            serverURL: serverURL,
                            actions: { shelfActions(for: $0) },
                            app: app,
                            onOpenLibrary: onOpenLibrary,
                            onSeeAllLatest: onSeeAllLatest,
                            onSeeAllResume: onSeeAllResume,
                            onSeeAllNextUp: onSeeAllNextUp,
                            onSeeAllCollections: onSeeAllCollections,
                            libraries: libraries
                        )
                    }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // Deliberately no canvas fill: the root supplies the background — glass or
        // flat — and repainting it here is what hid it. The hovered title's
        // picture sits on that, behind everything. See `HomeAmbient`.
        .background { HomeAmbientBackdrop(pipeline: pipeline, serverURL: serverURL, app: app) }
        .animation(Theme.Motion.transition, value: layout)
        // The libraries are empty on first appearance — they arrive from the sync a
        // moment later — and the .task below only ran once, so Home stayed bare until
        // you navigated away and back, which rebuilt the view. Reloading when they
        // actually change is the fix.
        // Keyed on the ids, not the records. `LibraryRecord` carries `itemCount`,
        // which the sync rewrites on every pass, so watching the whole array meant a
        // second full rebuild of the home screen at every launch — 1.3s of queries
        // returning counts identical to the load a moment earlier — for a number no
        // shelf displays. A library being added, removed or reordered is the only
        // change here that alters what the shelves should contain.
        .onChange(of: libraries.map(\.id)) { _, _ in
            Task {
                await model?.load(
                    libraries: libraries, layout: layout, reason: "libraries changed"
                )
            }
        }
        // Five sheets in one modifier, shared with every other surface that
        // shows tiles. See `EntryActions+Sheets`.
        .entryActions(entryState, in: entryContext)
        .collectionDeleteConfirm(
            target: $deleteCollectionTarget, repository: repository, app: app
        ) {
            await model?.load(libraries: libraries, layout: layout)
        }
        // Keyed on the token as well, so revealing a private library re-reads every
        // shelf. Nothing in this view's own inputs changes when that happens — the
        // queries simply start returning different rows — so without a key here the
        // home screen would keep showing the answer from before.
        .onDisappear { model?.isOnScreen = false }
        .task(id: Reading(token: app?.homeReloadToken ?? 0, repository: ObjectIdentifier(repository))) {
            let inRoom = app?.isShowingPrivateLibraries ?? false
            // Never one reading a repository the app has replaced: a room change is
            // told to the app's, and this would go on answering for the old room.
            let kept = self.model?.repository === repository ? self.model : nil
            let model = kept ?? HomeModel(repository: repository, inRoom: inRoom)
            // A kept model that missed the switch is cleared, never left drawing
            // the other room. See `HomeModel.init`.
            if model.inRoom != inRoom { model.clearForRoomChange(inRoom: inRoom) }
            self.model = model
            // So a finished sync can re-read the shelves without going through this
            // view's inputs. See `HomeModel.refresh`.
            app?.homeModel = model
            // Whatever the reveal toggle currently says. The Top 10 rows keep
            // private libraries out of the charts either way — see
            // `LibraryKinds.libraryIds`.
            model.privateLibraryIds = app?.privateLibraryIds ?? []
            model.isOnScreen = true
            // Changes missed while away: a named load, which always reads, never a
            // lifecycle one, which may be skipped as identical to the last.
            let missed = model.missedRefresh
            model.missedRefresh = nil
            await model.load(libraries: libraries, layout: layout,
                             reason: missed == nil ? "home appeared" : "after changes while away")
            // What the launch screen waits for. Every service being up is not the
            // same as there being something to look at, and this is the moment the
            // first screen actually has its content.
            app?.homeDidLoad = true
            app?.noteReady()
        }
    }

    @ViewBuilder
    private var loadingOrEmpty: some View {
        VStack(spacing: Theme.Space.md) {
            if model?.isLoading == true {
                ProgressView()
                Text("Loading your library…")
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textSecondary)
            } else {
                Image(systemName: "film.stack")
                    .font(Theme.Glyph.display())
                    .foregroundStyle(Theme.Palette.textDisabled)
                Text("Nothing here yet")
                    .font(Theme.Font.sectionHeader)
                    .foregroundStyle(Theme.Palette.textPrimary)
                Text("Once your libraries finish syncing, they'll show up here.")
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
