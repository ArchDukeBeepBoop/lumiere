import SwiftUI
import LumiereKit

/// Everything saved to this Mac, in one place.
///
/// The library to open with the server away: each title here plays from its
/// file on disk (see `PlayerModel.playbackRequest`, which prefers a completed
/// download). Read from the download table and the cache only — no server call,
/// so it opens the same on a train as at home.
///
/// Arranged by `DownloadedGroups`: what is on its way, what to go on with, then shows
/// and films as their libraries' own cards. A show opens to its episodes under it.
struct DownloadedView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    var app: AppModel

    @State var groups: DownloadedGroups?
    @State var freeBytes: Int64?
    @State var entryState = EntryActionState()
    /// The shows themselves, for their cards: a download holds only episodes.
    @State var shows: [String: LibraryEntry] = [:]
    @State var openShow: String?
    @State var sheet: Sheet?
    @State var underWay: [LibraryEntry] = []
    @AppStorage(Preference.cardStyles.name) var storedStyles = Preference.cardStyles.defaultValue
    @AppStorage(KeptShows.storageKey) var keptShows = Data()
    @Environment(\.animeLibraryIds) var animeLibraryIds

    enum Sheet: String, Identifiable { case trip, room; var id: String { rawValue } }

    var entryContext: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: { _ in await load() })
    }

    func actions(for entry: LibraryEntry) -> MetadataActions? {
        entryState.actions(for: entry, in: entryContext, extras: EntryActionExtras(
            // A show's card stands for its episodes that are here.
            removeDownload: { id in
                let held = groups?.shows.first { $0.id == id }?.episodes.map(\.id) ?? [id]
                for id in held { await app.removeDownload(itemId: id) }
            }
        ))
    }

    let columns = [GridItem(.adaptive(minimum: 140, maximum: 180), spacing: Theme.Space.lg, alignment: .top)]
    /// The cards are one width, so the columns are too.
    let wide = [GridItem(.adaptive(minimum: Theme.Art.ticketWidth, maximum: Theme.Art.ticketWidth), spacing: Theme.Space.lg, alignment: .topLeading)]

    var body: some View {
        Group {
            if let groups {
                if groups.isEmpty {
                    empty
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: Theme.Space.xxl) {
                            header(groups)
                            if !groups.missing.isEmpty { missingNotice(groups.missing) }
                            if !groups.pending.isEmpty { pendingSection(groups.pending) }
                            if !groups.goingOn.isEmpty { goingOn(groups.goingOn) }
                            if !groups.shows.isEmpty { showCards(groups.shows) }
                            if !groups.films.isEmpty { filmCards(groups.films) }
                        }
                        .padding(.horizontal, Theme.Space.shelfInset)
                        .padding(.vertical, Theme.Space.lg)
                    }
                    .keepsPlace("downloaded")
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .discreetNavigationTitle("Downloaded")
        .entryActions(entryState, in: entryContext)
        .sheet(item: $sheet) { sheet($0) }
        // The records are the source: a download finishing, or one removed,
        // changes them, and this page follows.
        .task(id: app.downloadRecords) { await load() }
        // Progress lives in the manager's memory, not the table, so the page
        // asks for it while anything is moving — and only while it is open.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                if app.downloadRecords.contains(where: { $0.state == .queued || $0.state == .downloading }) {
                    await app.refreshDownloads()
                }
            }
        }
    }

    private var empty: some View {
        VStack(spacing: Theme.Space.sm) {
            Image(systemName: "arrow.down.circle")
                .font(Theme.Glyph.xl())
                .foregroundStyle(Theme.Palette.textSecondary)
            Text("Nothing downloaded yet")
                .font(Theme.Font.sectionHeader)
                .foregroundStyle(Theme.Palette.textPrimary)
            Text("Choose Download on a film or episode to keep it on this Mac and watch it with the server away.")
                .font(Theme.Font.body)
                .foregroundStyle(Theme.Palette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: 420)
            Button("Pack for a Trip…") { sheet = .trip }
                .padding(.top, Theme.Space.sm)
            if !underWay.isEmpty { readyOffers }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func load() async {
        let records = app.downloadRecords
        // Through the privacy filter, as every cross-library list is: a title
        // saved from a private library stays out of sight outside the room.
        // A failed read keeps what is shown, rather than saying nothing is downloaded.
        guard let entries = try? await repository.entriesById(records.map(\.itemId)) else { return }
        let found = await repository.visible(entries)
        let arranged = DownloadedGroups(records: records, entries: found, missing: await DownloadManager.missing(records))
        if let held = try? await repository.entriesById(arranged.shows.map(\.id)) {
            shows = Dictionary(held.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        }
        groups = arranged
        if DemoFixtures.isEnabled, let asked = DemoPicture.sheetAsked { sheet = Sheet(rawValue: asked) }
        freeBytes = await DiskQueue.read { (try? DownloadManager.defaultDirectory()).flatMap(DownloadSpace.freeBytes(at:)) }
        guard arranged.isEmpty, underWay.isEmpty,
              let next = try? await repository.nextUpEntries(limit: 3) else { return }
        underWay = (try? await repository.entriesById(next.compactMap(\.item.seriesId))) ?? []
    }
}
