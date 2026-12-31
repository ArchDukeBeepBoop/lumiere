import SwiftUI
import LumiereKit

/// What is narrowing the wall, each removed with a click.
struct FilterChips: View {
    @Binding var filter: TitleFilter
    let total: Int
    let clear: () -> Void

    var body: some View {
        TagFlow(spacing: Theme.Space.sm) {
            ForEach(TitleFilter.Field.allCases) { field in
                ForEach(filter[field].sorted(), id: \.self) { value in
                    chip(prefix(field) + TitleFilter.label(value, in: field)) { filter.toggle(value, in: field) }
                }
            }
            if let rating = filter.minimumRating {
                chip("Rated \(rating.formatted())+") { filter.minimumRating = nil }
            }
            if let watch = filter.watch { chip(watch.title) { filter.watch = nil } }
            if let length = filter.length { chip(length.title) { filter.length = nil } }
            if filter.favouritesOnly { chip("Favourites") { filter.favouritesOnly = false } }
            if filter.incompleteOnly { chip("Not all there") { filter.incompleteOnly = false } }
            Button("Clear All", action: clear)
                .buttonStyle(.plain)
                .font(Theme.Font.captionLarge)
                .foregroundStyle(Theme.Palette.accent)
                .padding(.vertical, Theme.Space.xs)
        }
    }

    /// "English" alone could be any of three things.
    private func prefix(_ field: TitleFilter.Field) -> String {
        switch field {
        case .audio: return "Audio: "
        case .subtitles: return "Subtitles: "
        default: return ""
        }
    }

    private func chip(_ text: String, remove: @escaping () -> Void) -> some View {
        Button(action: remove) {
            HStack(spacing: Theme.Space.xs) {
                Text(text)
                Image(systemName: "xmark").font(Theme.Glyph.xs(.bold)).opacity(0.6)
            }
            .font(Theme.Font.captionLarge)
            .foregroundStyle(Theme.Palette.textPrimary)
            .padding(.horizontal, Theme.Space.md)
            .padding(.vertical, Theme.Space.xs)
            .background(Theme.Palette.surfaceRaised, in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .labelledHelp("Remove \(text)")
    }
}
