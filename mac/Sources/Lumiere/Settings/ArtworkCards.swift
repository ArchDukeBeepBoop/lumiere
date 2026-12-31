import SwiftUI
import LumiereKit

/// Settings › Upkeep: the jobs that fetch, keep and clear artwork.
struct OfflineArtworkCard: View {
    let app: AppModel

    var body: some View {
        SettingsCard(title: "Offline Artwork", icon: "arrow.down.circle") {
            if let progress = app.prefetchProgress {
                VStack(alignment: .leading, spacing: Theme.Space.xs) {
                    ProgressView(value: progress.fraction)
                        .tint(Theme.Palette.accent)
                    HStack {
                        Text("\(progress.done) of \(progress.total) · \(progress.bytesCached / 1_000_000) MB cached")
                            .font(Theme.Font.caption)
                            .foregroundStyle(Theme.Palette.textMuted)
                        Spacer()
                        Button("Stop") { Task { await app.cancelPrefetch() } }
                    }
                }
            } else {
                Button("Download All Artwork") {
                    Task { await app.prefetchArtwork(widths: ArtworkPrefetcher.uiWidths, scale: 2) }
                }
                SettingsNote("Downloads every poster so browsing works with the server off. You can keep using Lumiere while it runs.")
            }
        }
    }
}

struct MissingArtworkCard: View {
    let app: AppModel
    @State private var isConfirmingReplaceArtwork = false

    var body: some View {
        SettingsCard(title: "Missing Artwork", icon: "photo") {
            if let progress = app.artworkFetchProgress {
                VStack(alignment: .leading, spacing: Theme.Space.xs) {
                    ProgressView(value: progress.fraction)
                        .tint(Theme.Palette.accent)
                    Text(progress.currentTitle)
                        .font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textSecondary)
                        .lineLimit(1)
                    HStack {
                        Text("\(progress.done) of \(progress.total) · \(progress.applied) found")
                            .font(Theme.Font.caption)
                            .foregroundStyle(Theme.Palette.textMuted)
                        Spacer()
                        Button("Stop") { Task { await app.cancelArtworkFetch() } }
                    }
                }
            } else {
                Button("Find Missing Posters") {
                    Task { await app.fetchArtwork(missingOnly: true) }
                }
                SettingsNote("Gives every title without a poster the best one your server's providers offer. Right-click a title and choose Artwork to pick your own.")

                Button("Replace All Posters…") { isConfirmingReplaceArtwork = true }
                SettingsNote("Fetches artwork again for everything, for a library whose posters are wrong.")
            }
        }
        // Confirmed, because unlike the missing-only pass this overwrites artwork
        // that is already there, including anything chosen by hand.
        .confirmationDialog(
            "Replace all posters?",
            isPresented: $isConfirmingReplaceArtwork,
            titleVisibility: .visible
        ) {
            Button("Replace All", role: .destructive) {
                Task { await app.fetchArtwork(missingOnly: false) }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Replaces every poster with the one your server's providers rate highest, including ones you picked. No files are touched.")
        }
    }
}

struct ArtworkCacheCard: View {
    let app: AppModel
    @State private var bytes: Int?
    @State private var isClearing = false

    var body: some View {
        SettingsCard(title: "Artwork Cache", icon: "photo.stack") {
            LabeledContent("On this Mac", value: bytes.map { ByteCountFormatter.string(fromByteCount: Int64($0), countStyle: .file) } ?? "—")
            SettingsNote("Posters and backdrops, kept so that browsing is quick. Cleared, they are fetched again as you look.")
            Button(isClearing ? "Clearing…" : "Clear Artwork Cache") {
                Task {
                    isClearing = true
                    await app.imagePipeline?.clearAll()
                    await measure()
                    isClearing = false
                }
            }
            .disabled(isClearing)
        }
        .task { await measure() }
    }

    private func measure() async { bytes = await app.imagePipeline?.diskByteCount() }
}
