import SwiftUI
import LumiereKit

extension DownloadedView {

    /// How long it lasts, what it takes, what room is left, and what to do about it.
    func header(_ groups: DownloadedGroups) -> some View {
        var parts = groups.saved.isEmpty ? [] : [groups.about + " on this Mac"]
        if let freeBytes {
            parts.append(ByteCountFormatter.string(fromByteCount: freeBytes, countStyle: .file) + " free")
        }
        return VStack(alignment: .leading, spacing: Theme.Space.xxs) {
            HStack(spacing: Theme.Space.md) {
                Text(parts.joined(separator: " · "))
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .monospacedDigit()
                Spacer(minLength: Theme.Space.md)
                Button("Pack for a Trip…") { sheet = .trip }
                Button("Make Room…") { sheet = .room }.disabled(groups.saved.isEmpty)
            }
            if let freeBytes, freeBytes < DownloadSpace.reserveBytes * 2 {
                Text("Space is low. Downloads stop before they would leave less than 5 GB free.")
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.danger)
            }
        }
    }

    // MARK: - On its way

    func pendingSection(_ pending: [DownloadedGroups.Pending]) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            sectionTitle("In Progress")
            VStack(spacing: 0) {
                ForEach(pending) { row($0) }
            }
            .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card, style: .continuous))
        }
    }

    private func row(_ item: DownloadedGroups.Pending) -> some View {
        HStack(spacing: Theme.Space.md) {
            VStack(alignment: .leading, spacing: Theme.Space.xxs) {
                Text(title(item.entry))
                    .font(Theme.Font.cardTitle)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(1)
                Text(status(item.record))
                    .font(Theme.Font.caption)
                    .foregroundStyle(item.record.state == .failed ? Theme.Palette.danger : Theme.Palette.textSecondary)
                    .lineLimit(2)
                    .monospacedDigit()
                if item.record.state == .downloading {
                    ProgressView(value: item.record.fraction ?? 0)
                        .tint(Theme.Palette.accent)
                }
            }
            Spacer(minLength: Theme.Space.md)
            if item.record.state == .failed {
                Button("Retry") { Task { await app.download(itemId: item.entry.id) } }
            }
            Button(item.record.state == .failed ? "Remove" : "Cancel") {
                Task { await app.removeDownload(itemId: item.entry.id) }
            }
        }
        .padding(Theme.Space.md)
        .overlay(alignment: .bottom) { Rectangle().fill(Theme.Palette.hairline).frame(height: 1) }
    }

    /// "Show — S2E5 · Title" for an episode, the name alone for anything else.
    private func title(_ entry: LibraryEntry) -> String {
        guard entry.item.itemType == .episode, let show = entry.item.seriesName else { return entry.item.name }
        let number = entry.item.indexNumber.map { "S\(entry.item.parentIndexNumber ?? 1)E\($0) · " } ?? ""
        return "\(show) — \(number)\(entry.item.name)"
    }

    private func status(_ record: DownloadRecord) -> String {
        let size: (Int64) -> String = { ByteCountFormatter.string(fromByteCount: $0, countStyle: .file) }
        switch record.state {
        case .complete: return ""
        case .queued: return "Waiting to download"
        case .failed: return record.errorMessage.map { "Failed: \($0)" } ?? "Download failed"
        case .downloading:
            guard let total = record.totalBytes else { return "Downloading" }
            return "\(size(record.receivedBytes)) of \(size(total)) · \(Int((record.fraction ?? 0) * 100))%"
        }
    }

    func sectionTitle(_ text: String) -> some View {
        Text(text)
            .font(Theme.Font.shelfTitle)
            .foregroundStyle(Theme.Palette.textPrimary)
    }
}
