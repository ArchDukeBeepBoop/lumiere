import SwiftUI
import LumiereKit

/// One line of History: when, what (an episode under its show), and how far.
struct HistoryRow: View {
    let entry: LibraryEntry

    var body: some View {
        HStack(spacing: Theme.Space.md) {
            Text(time).monospacedDigit().foregroundStyle(Theme.Palette.textMuted)
                .frame(width: 64, alignment: .leading)
            Image(systemName: entry.item.type == "Episode" ? "tv" : "film")
                .foregroundStyle(Theme.Palette.accent).frame(width: 16)
            VStack(alignment: .leading, spacing: 0) {
                Text(title).lineLimit(1)
                if let subtitle {
                    Text(subtitle).lineLimit(1).font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Text(progress).monospacedDigit().foregroundStyle(Theme.Palette.textSecondary)
                .frame(width: 90, alignment: .trailing)
        }
        .font(Theme.Font.captionLarge)
        .foregroundStyle(Theme.Palette.textPrimary)
        .padding(.vertical, 2)
    }

    /// The show leads for an episode — "which show was that" is the question.
    private var title: String {
        entry.item.type == "Episode" ? (entry.item.seriesName ?? entry.item.name) : entry.item.name
    }

    private var subtitle: String? {
        guard entry.item.type == "Episode" else { return entry.item.productionYear.map(String.init) }
        return [entry.item.episodeCode(), entry.item.name].compactMap { $0 }.joined(separator: " · ")
    }

    private var time: String {
        entry.userData?.lastPlayedDate?.formatted(date: .omitted, time: .shortened) ?? ""
    }

    private var progress: String {
        guard let data = entry.userData else { return "" }
        if data.played { return "Watched" }
        if let percent = data.playedPercentage, percent > 0 { return "\(Int(percent))%" }
        return "Started"
    }
}
