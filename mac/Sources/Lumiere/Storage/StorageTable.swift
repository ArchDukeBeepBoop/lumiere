import SwiftUI
import LumiereKit

/// One board of the storage page as a dense list: a row per title — name,
/// library, size, how much was watched, rating. Clicking opens the title.
struct StorageTable: View {
    let titles: [LibraryStats.Title]
    /// Lowest Rated comes in per library: a heading before each.
    var grouped = false
    /// Heaviest shows gigabytes per hour in place of the year.
    var perHour = false

    var body: some View {
        if titles.isEmpty {
            Text("Nothing here in this room.")
                .font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                .padding(.horizontal, Theme.Space.shelfInset)
        } else {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(Array(titles.enumerated()), id: \.element.id) { index, title in
                    if grouped, index == 0 || titles[index - 1].library != title.library {
                        Text(title.library)
                            .font(Theme.Font.captionLarge.weight(.semibold))
                            .foregroundStyle(Theme.Palette.textSecondary)
                            .padding(.top, index == 0 ? 0 : Theme.Space.lg)
                            .padding(.bottom, Theme.Space.xs)
                            .padding(.horizontal, Theme.Space.md)
                    }
                    row(title, rank: index + 1)
                        .background(index.isMultiple(of: 2) ? Color.clear : Theme.Palette.surface.opacity(0.5))
                }
            }
            .padding(.horizontal, Theme.Space.shelfInset)
        }
    }

    private func row(_ title: LibraryStats.Title, rank: Int) -> some View {
        Button {
            NotificationCenter.default.post(name: .openDetail, object: title.id)
        } label: {
            HStack(spacing: Theme.Space.md) {
                Text("\(rank)").monospacedDigit().foregroundStyle(Theme.Palette.textMuted)
                    .frame(width: 28, alignment: .trailing)
                Image(systemName: title.type == "Series" ? "tv" : "film")
                    .foregroundStyle(Theme.Palette.accent).frame(width: 16)
                Text(title.name).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                if !grouped {
                    Text(title.library).lineLimit(1).foregroundStyle(Theme.Palette.textSecondary)
                        .frame(width: 140, alignment: .leading)
                }
                Text(ByteCountFormatter.string(fromByteCount: title.bytes, countStyle: .file))
                    .monospacedDigit().frame(width: 80, alignment: .trailing)
                Text(watched(title)).foregroundStyle(Theme.Palette.textSecondary)
                    .frame(width: 90, alignment: .leading)
                Text(title.rating.map { String(format: "★ %.1f", $0) } ?? "—")
                    .monospacedDigit().foregroundStyle(Theme.Palette.textSecondary)
                    .frame(width: 56, alignment: .leading)
                Text(lastColumn(title)).monospacedDigit().foregroundStyle(Theme.Palette.textMuted)
                    .frame(width: 80, alignment: .trailing)
            }
            .font(Theme.Font.captionLarge)
            .foregroundStyle(Theme.Palette.textPrimary)
            .padding(.horizontal, Theme.Space.md)
            .frame(height: 26)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func watched(_ title: LibraryStats.Title) -> String {
        if title.played == 0 { return "Unwatched" }
        if title.played >= title.files { return "Watched" }
        return "\(title.played) of \(title.files)"
    }

    private func lastColumn(_ title: LibraryStats.Title) -> String {
        if perHour, let rate = title.gigabytesPerHour { return String(format: "%.1f GB/h", rate) }
        return title.year.map(String.init) ?? ""
    }
}
