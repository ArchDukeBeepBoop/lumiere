import SwiftUI
import LumiereKit

/// What could go to the Trash, the watched first and chosen already, with what it frees.
struct MakeRoomSheet: View {
    let clearing: DownloadClearing
    let pipeline: ImagePipeline
    let serverURL: URL
    let app: AppModel
    let close: () -> Void

    /// By list as well as by title: a show half watched stands in both.
    @State private var turned: Set<String> = []

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            DownloadSheetHeader(title: "Make Room", line: "What you choose goes to the Trash. The library keeps its own copy.", close: close)
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.Space.xs) {
                    list("Watched", clearing.watched, true)
                    list("Not Watched Yet", clearing.unwatched, false)
                }
            }
            HStack {
                Spacer()
                Button(going.isEmpty ? "Nothing Chosen" : "Free \(size(going))") {
                    let ids = going.flatMap { $0.entries.map(\.id) }
                    close()
                    Task { for id in ids { await app.removeDownload(itemId: id) } }
                }
                .buttonStyle(.borderedProminent)
                .keyboardShortcut(.defaultAction)
                .disabled(going.isEmpty)
            }
        }
        .padding(Theme.Space.lg)
        .frame(width: 520, height: 560)
        .glassSheet()
    }

    private var going: [DownloadBatch] {
        clearing.watched.filter { goes($0, true) } + clearing.unwatched.filter { goes($0, false) }
    }

    private func key(_ batch: DownloadBatch, _ watched: Bool) -> String { "\(batch.id) \(watched)" }
    private func goes(_ batch: DownloadBatch, _ watched: Bool) -> Bool { watched != turned.contains(key(batch, watched)) }

    private func size(_ batches: [DownloadBatch]) -> String {
        ByteCountFormatter.string(fromByteCount: batches.reduce(0) { $0 + $1.bytes }, countStyle: .file)
    }

    @ViewBuilder
    private func list(_ title: String, _ batches: [DownloadBatch], _ watched: Bool) -> some View {
        if !batches.isEmpty {
            Text(title).font(Theme.Font.cardTitle).foregroundStyle(Theme.Palette.textSecondary).padding(.top, Theme.Space.sm)
            ForEach(batches) { batch in
                DownloadBatchRow(batch: batch, isTaken: goes(batch, watched), serverURL: serverURL, pipeline: pipeline) {
                    turned.formSymmetricDifference([key(batch, watched)])
                }
            }
        }
    }
}
