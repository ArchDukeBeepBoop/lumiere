import LumiereKit
import SwiftUI

/// The head of an open folder: its name, what is in it, what its files' names have in common, and the folders beside it.
struct FolderHeading: View {
    let name: String
    let summary: String
    /// Left out of the names below. See `SharedName`.
    let shared: String
    let previous: LibraryEntry?
    let next: LibraryEntry?
    let onOpen: (LibraryEntry) -> Void
    let onPlayAny: (() -> Void)?
    /// The still whose colour the folder has, here as on its tile.
    let still: ImageRequest?
    let pipeline: ImagePipeline

    @State private var colour = PosterColour()

    var body: some View {
        HStack(alignment: .bottom, spacing: Theme.Space.lg) {
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                Text(name)
                    .font(Theme.Font.shelfTitle)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(2)
                    .textSelection(.enabled)
                Text(summary).font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textSecondary)
                if !shared.isEmpty {
                    Text("All named “\(shared)”")
                        .font(Theme.Font.captionLarge)
                        .foregroundStyle(Theme.Palette.textMuted)
                        .lineLimit(1)
                        .truncationMode(.middle)
                }
            }
            Spacer(minLength: Theme.Space.lg)
            if let onPlayAny {
                Button("Play One at Random", action: onPlayAny).help("Plays any video from this folder")
            }
            if previous != nil || next != nil {
                HStack(spacing: Theme.Space.xs) {
                    step(previous, "chevron.left", "Previous folder")
                    step(next, "chevron.right", "Next folder")
                }
            }
        }
        .padding(Theme.Space.lg)
        .background { colour.stock }
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.card, style: .continuous))
        .task(id: still) { colour = await PosterColour.read(still, pipeline) }
    }

    private func step(_ folder: LibraryEntry?, _ icon: String, _ words: String) -> some View {
        Button { if let folder { onOpen(folder) } } label: { Image(systemName: icon) }
            .disabled(folder == nil)
            .labelledHelp(folder.map { "\(words): \($0.item.name)" } ?? words)
    }
}
