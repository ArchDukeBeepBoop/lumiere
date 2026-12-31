import SwiftUI
import LumiereKit

/// What takes the disk, for the room that is open. The server adds up every
/// title's files; clicking one opens its page, which is where deleting is.
struct StorageView: View {
    let app: AppModel

    enum Board: String, CaseIterable, Identifiable {
        case largest = "Largest", watched = "Watched", untouched = "Untouched"
        case lowest = "Lowest Rated", heaviest = "Heaviest"
        var id: String { rawValue }

        var note: String {
            switch self {
            case .largest: "The films and shows taking the most space."
            case .watched: "Finished, and still on the disk."
            case .untouched: "Added over a year ago and never played."
            case .lowest: "The lowest rated in each library. Ties go by size."
            case .heaviest: "The most gigabytes per hour of running time. A smaller copy saves most here."
            }
        }
    }

    @State private var stats: LibraryStats?
    @State private var failed = false
    @AppStorage("storageBoard") private var board: Board = .largest

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xl) {
                ShelfTitleCard(title: "Storage", subtitle: subtitle)
                if failed, stats == nil {
                    EmptyStateView(reason: .empty(icon: "wifi.exclamationmark",
                                                  title: "Couldn’t reach the server for storage", detail: nil))
                } else if let stats {
                    StorageLibraries(libraries: stats.libraries, total: stats.bytes)
                    Picker("Show", selection: $board) {
                        ForEach(Board.allCases) { Text($0.rawValue).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                    .frame(maxWidth: 620)
                    .padding(.horizontal, Theme.Space.shelfInset)
                    Text(board.note)
                        .font(Theme.Font.captionLarge)
                        .foregroundStyle(Theme.Palette.textSecondary)
                        .padding(.horizontal, Theme.Space.shelfInset)
                    StorageTable(titles: titles(stats), grouped: board == .lowest, perHour: board == .heaviest)
                } else {
                    ProgressView().frame(maxWidth: .infinity).padding(.vertical, Theme.Space.xxl)
                }
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .polishedScrolling()
        .keepsPlace("storage", order: board.rawValue)
        .discreetNavigationTitle("Storage")
        .task(id: app.isShowingPrivateLibraries) { await load() }
        .onChange(of: app.isShowingPrivateLibraries) { stats = nil }
    }

    private var subtitle: String? {
        guard let stats else { return nil }
        let size = ByteCountFormatter.string(fromByteCount: stats.bytes, countStyle: .file)
        return "\(size) · \(stats.files.formatted()) files · \(Int(stats.hours).formatted()) hours"
    }

    private func titles(_ stats: LibraryStats) -> [LibraryStats.Title] {
        switch board {
        case .largest: stats.largest
        case .watched: stats.watched
        case .untouched: stats.neverWatched
        case .lowest: stats.lowestRated
        case .heaviest: stats.heaviest
        }
    }

    private func load() async {
        guard let client = app.client else { return }
        do {
            stats = try await client.libraryStats(privateRoom: app.isShowingPrivateLibraries)
            failed = false
        } catch {
            // Its own state: an unreachable server is not "nothing to free".
            failed = true
        }
    }
}

/// Each library's share of the disk, as a bar against the whole.
struct StorageLibraries: View {
    let libraries: [LibraryStats.Library]
    let total: Int64

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            ForEach(libraries) { library in
                HStack(spacing: Theme.Space.md) {
                    Text(library.name).lineLimit(1).frame(width: 160, alignment: .leading)
                    GeometryReader { geo in
                        Capsule().fill(Theme.Palette.surfaceRaised)
                            .overlay(alignment: .leading) {
                                Capsule().fill(Theme.Palette.accent)
                                    .frame(width: geo.size.width * share(library))
                            }
                    }
                    .frame(height: 8)
                    Text(ByteCountFormatter.string(fromByteCount: library.bytes, countStyle: .file))
                        .monospacedDigit().foregroundStyle(Theme.Palette.textSecondary)
                        .frame(width: 80, alignment: .trailing)
                    Text("\(library.titles) titles").foregroundStyle(Theme.Palette.textMuted)
                        .frame(width: 90, alignment: .leading)
                }
                .font(Theme.Font.captionLarge)
            }
        }
        .frame(maxWidth: 720)
        .padding(.horizontal, Theme.Space.shelfInset)
    }

    private func share(_ library: LibraryStats.Library) -> CGFloat {
        total > 0 ? CGFloat(Double(library.bytes) / Double(total)) : 0
    }
}
