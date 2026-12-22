import SwiftUI

/// A shelf's title and subtitle, with its See All. Loud by weight, not
/// colour: the accent is for progress and the one primary action.
struct ShelfTitleCard: View {
    let title: String
    /// A short second line — a server name, an item count.
    var subtitle: String?
    var note: String? = nil
    /// "See All". Absent on shelves that have no fuller version of themselves,
    /// like Continue Watching.
    var action: (() -> Void)?
    /// What the pill says, and its glyph.
    ///
    /// "See All" for a shelf that has a fuller version of itself; "Refresh" for one
    /// that changes what it is showing rather than showing more of it. The two are
    /// different promises and the button should not make the wrong one.
    var actionTitle: String = "See All"
    var actionIcon: String = "chevron.right"

    @State private var isHoveringSeeAll = false
    @Environment(\.programmeLabel) private var label

    var body: some View {
        HStack(alignment: .lastTextBaseline, spacing: Theme.Space.md) {
            VStack(alignment: .leading, spacing: Theme.Space.xxs) {
                if let label { ProgrammeEyebrow(text: label) }
                Text(title)
                    .font(Theme.Font.shelfTitle)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    // Bold display type sets loose by default; pulling it in is
                    // most of what makes a heading look set rather than typed.
                    .tracking(-0.4)
                    .lineLimit(1)
                PaperRule()
                if let subtitle {
                    Text(subtitle)
                        .font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textMuted)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: Theme.Space.lg)
            if let note {
                Text(note)
                    .font(Theme.Font.voice)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .lineLimit(1)
            }
            if let action {
                seeAll(action)
            }
        }
        .padding(.horizontal, Theme.Space.shelfInset)
    }

    private func seeAll(_ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Theme.Space.xs) {
                Text(actionTitle)
                Image(systemName: actionIcon).font(Theme.Font.badge)
            }
            .font(Theme.Font.cardTitle)
            .foregroundStyle(
                isHoveringSeeAll ? Theme.Palette.textPrimary : Theme.Palette.textSecondary
            )
            .padding(.horizontal, Theme.Space.md)
            .padding(.vertical, Theme.Space.xs)
            // A fill only while hovered. Twelve permanently filled pills down a
            // home screen compete with the artwork they are meant to point at.
            .background(
                isHoveringSeeAll ? Theme.Palette.surfaceRaised : Theme.Palette.surface,
                in: Capsule()
            )
            .overlay {
                Capsule().strokeBorder(Theme.Palette.hairline, lineWidth: 1)
            }
        }
        .buttonStyle(.plain)
        .onHover { isHoveringSeeAll = $0 }
        .animation(Theme.Motion.hover, value: isHoveringSeeAll)
    }
}
