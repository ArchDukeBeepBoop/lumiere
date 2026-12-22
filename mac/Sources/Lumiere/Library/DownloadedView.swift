import SwiftUI
import LumiereKit

/// Everything saved to this Mac, in one place.
///
/// The library to open with the server away: each title here plays from its
/// file on disk (see `PlayerModel.playbackRequest`, which prefers a completed
/// download). Read from the download table and the cache only — no server call,
/// so it opens the same on a train as at home.
///
/// Arranged by `DownloadedGroups`: what is still on its way at the top, with its
/// progress and a Retry or Cancel; then films; then each show with its episodes.
/// The header says how much the downloads take and how much room is left, since
/// the disk is the thing a download can run out of.
struct DownloadedView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    var app: AppModel

    @State var groups: DownloadedGroups?
    @State var freeBytes: Int64?
    @State var entryState = EntryActionState()

    var entryContext: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: { _ in await load() })
    }

    func actions(for entry: LibraryEntry) -> MetadataActions? {
        entryState.actions(for: entry, in: entryContext, extras: EntryActionExtras(
            removeDownload: { id in await app.removeDownload(itemId: id) }
        ))
    }

    let columns = [
        GridItem(.adaptive(minimum: 140, maximum: 180), spacing: Theme.Space.lg, alignment: .top)
    ]

    var body: some View {
        Group {
            if let groups {
                if groups.isEmpty {
                    empty
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: Theme.Space.xxl) {
                            header(groups)
                            if !groups.pending.isEmpty { pendingSection(groups.pending) }
                            if !groups.films.isEmpty { grid("Films", groups.films) }
                            ForEach(groups.shows) { show in grid(show.name, show.episodes) }
                        }
                        .padding(.horizontal, Theme.Space.xxl)
                        .padding(.vertical, Theme.Space.lg)
                    }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .discreetNavigationTitle("Downloaded")
        .entryActions(entryState, in: entryContext)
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
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func load() async {
        let records = app.downloadRecords
        // Through the privacy filter, as every cross-library list is: a title
        // saved from a private library stays out of sight outside the room.
        let found = await repository.visible(
            (try? await repository.entriesById(records.map(\.itemId))) ?? []
        )
        groups = DownloadedGroups(records: records, entries: found)
        freeBytes = (try? DownloadManager.defaultDirectory()).flatMap(DownloadSpace.freeBytes(at:))
    }
}
