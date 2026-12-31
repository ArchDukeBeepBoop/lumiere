import SwiftUI
import LumiereKit

/// A show's episodes or a film, to take or leave with one click.
struct DownloadBatchRow: View {
    let batch: DownloadBatch
    let isTaken: Bool
    let serverURL: URL
    let pipeline: ImagePipeline
    let toggle: () -> Void

    @Environment(\.displayScale) private var scale
    private static let poster: CGFloat = 34

    var body: some View {
        Button(action: toggle) {
            HStack(spacing: Theme.Space.md) {
                Image(systemName: isTaken ? "checkmark.circle.fill" : "circle")
                    .font(Theme.Glyph.md())
                    .foregroundStyle(isTaken ? Theme.Palette.accent : Theme.Palette.textMuted)
                if let first = batch.entries.first {
                    RemoteImage(request: .poster(for: first, serverURL: serverURL, width: Self.poster, scale: scale), pipeline: pipeline)
                        .frame(width: Self.poster, height: Self.poster / Theme.Art.posterAspect)
                        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(batch.name)
                        .font(Theme.Font.cardTitle)
                        .foregroundStyle(Theme.Palette.textPrimary)
                        .lineLimit(1)
                    Text(line)
                        .font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textSecondary)
                        .monospacedDigit()
                }
                Spacer(minLength: 0)
            }
            .padding(Theme.Space.sm)
            .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isTaken ? .isSelected : [])
    }

    private var line: String {
        [batch.which, MetadataLine.runtimeText(Double(batch.minutes) * 60) ?? "",
         ByteCountFormatter.string(fromByteCount: batch.bytes, countStyle: .file)]
            .filter { !$0.isEmpty }.joined(separator: " · ")
    }
}

/// The name of one of the Downloaded page's sheets, a line on it, and the way out.
struct DownloadSheetHeader: View {
    let title: String
    let line: String
    let close: () -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(Theme.Font.sectionHeader).foregroundStyle(Theme.Palette.textPrimary)
                Text(line).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                    .monospacedDigit().fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: Theme.Space.md)
            Button("Close", action: close).keyboardShortcut(.cancelAction)
        }
    }
}
