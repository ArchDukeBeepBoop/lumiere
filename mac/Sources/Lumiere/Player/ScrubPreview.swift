import SwiftUI
import LumiereKit

/// The card that follows the pointer along the scrubber: the time under it,
/// and the chapter or bookmark there when the file names one — the answer to
/// "where am I dragging to".
///
/// It once carried a frame from the server's scrubbing previews as well. Those
/// took 7 GB for a seventh of the library and were made by decoding the file
/// being watched, so they were removed (2026-11-12).
struct ScrubPreview: View {
    let model: PlayerModel
    let seconds: Double

    var body: some View {
        // The chapter under the pointer, named, where the file names its
        // chapters: the ticks on the bar said where, never what.
        Text((bookmarkName ?? chapterName).map { "\(Timecode.string(seconds))  ·  \($0)" }
             ?? Timecode.string(seconds))
            .lineLimit(1)
            .truncationMode(.tail)
            .font(Theme.Font.scrubTimecode)
            .foregroundStyle(Theme.Palette.onPlayerChrome)
            .padding(.horizontal, Theme.Space.sm)
            .padding(.vertical, Theme.Space.xs)
            .background(Theme.PlayerPalette.surfaceBottom)
            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.scrubCard, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: Theme.Radius.scrubCard, style: .continuous)
                    .strokeBorder(Theme.PlayerPalette.surfaceStroke, lineWidth: 1)
            }
            // One card on screen at a time, so a single shadow is what lifts it off a
            // bright frame rather than a cost paid per element.
            .shadow(
                color: Theme.PlayerPalette.surfaceShadow,
                radius: Theme.PlayerMetric.surfaceShadow,
                y: Theme.PlayerMetric.surfaceShadowY
            )
            .allowsHitTesting(false)
    }

    /// A bookmark under the pointer — within half a percent of the film, or
    /// five seconds, whichever is more — so hovering its dot names it.
    private var bookmarkName: String? {
        let reach = max(5, model.duration * 0.005)
        return model.bookmarks
            .min { abs($0.seconds - seconds) < abs($1.seconds - seconds) }
            .flatMap { abs($0.seconds - seconds) <= reach ? $0.label : nil }
    }

    /// The named chapter at this point, or nil — files with "Chapter 3" for
    /// every name say nothing a timecode does not.
    private var chapterName: String? {
        guard let chapter = model.chapters.last(where: { $0.startSeconds <= seconds + 0.5 }),
              let name = chapter.name, !name.isEmpty,
              name.range(of: #"^(chapter\s*)?\d+$"#, options: [.regularExpression, .caseInsensitive]) == nil
        else { return nil }
        return name
    }
}
