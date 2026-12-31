import LumiereKit
import SwiftUI

/// What the pointer is over in the columns. Only the pane beside them reads it, so pointing redraws nothing else.
@MainActor @Observable
final class FolderPeek {
    var entry: LibraryEntry?
}

/// Beside the columns: the video or folder under the pointer, with its whole name, which a column has no room for.
struct FolderPeekPane: View {
    let peek: FolderPeek
    /// Until something is pointed at: the open folder.
    let resting: LibraryEntry?
    let contents: [String: FolderContents]
    let serverURL: URL
    let pipeline: ImagePipeline
    let name: (LibraryEntry) -> String

    private var width: CGFloat { Theme.Art.peekWidth - Theme.Space.lg * 2 }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            if let entry = peek.entry ?? resting {
                SmallStill(entry: entry, held: contents[entry.id], width: width, serverURL: serverURL, pipeline: pipeline)
                Text(entry.item.isFolder ? entry.item.name : name(entry))
                    .font(Theme.Font.cardTitleLarge)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                ForEach(facts(entry), id: \.self) {
                    Text($0).font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textSecondary)
                }
                IncompleteMark(item: entry.item, style: .inRow)
            } else {
                Text("Point at a video or a folder to see it here.")
                    .font(Theme.Font.captionLarge)
                    .foregroundStyle(Theme.Palette.textMuted)
            }
            Spacer(minLength: 0)
        }
        .padding(Theme.Space.lg)
        .frame(width: Theme.Art.peekWidth, alignment: .topLeading)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private func facts(_ entry: LibraryEntry) -> [String] {
        let held = contents[entry.id]
        let length = entry.remainingText ?? FolderContents.length(entry.item.runtimeSeconds ?? 0)
        let added = FolderArrangement.added(entry, held)?.formatted(date: .long, time: .omitted)
        return [entry.item.isFolder ? held?.summary : length,
                entry.isPlayed ? "Watched" : nil,
                added.map { entry.item.isFolder ? "Newest from \($0)" : "Added \($0)" }].compactMap { $0 }
    }
}
