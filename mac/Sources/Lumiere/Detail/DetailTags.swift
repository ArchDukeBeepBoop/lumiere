import SwiftUI
import LumiereKit

/// Every title's tags, each opening the titles that share it (2026-12-21).
/// An episode shows its show's — the keywords are kept on the show.
struct DetailTags: View {
    let model: DetailModel

    var body: some View {
        let tags = LibraryRepository.displayTags(
            (model.displayedDetail?.tags?.isEmpty == false ? model.displayedDetail?.tags : model.detail?.tags) ?? [])
        if !tags.isEmpty {
            DetailSection(title: "Tags") {
                TagFlow(spacing: Theme.Space.sm) {
                    ForEach(tags, id: \.self) { tag in
                        NavigationLink(value: TagRoute(name: tag)) {
                            Text(tag)
                                .font(Theme.Font.captionLarge)
                                .foregroundStyle(Theme.Palette.textPrimary)
                                .padding(.horizontal, Theme.Space.md)
                                .padding(.vertical, Theme.Space.xs)
                                .background(Theme.Palette.surfaceRaised, in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .labelledHelp("Titles tagged \(tag)")
                    }
                }
                .frame(maxWidth: DetailMetrics.aboutMeasure, alignment: .leading)
            }
        }
    }
}

/// Lays its children in rows, wrapping when a row is full.
struct TagFlow: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        let width = rows.map { $0.width }.max() ?? 0
        let height = rows.reduce(0) { $0 + $1.height } + spacing * CGFloat(max(rows.count - 1, 0))
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(width: bounds.width, subviews: subviews) {
            var x = bounds.minX
            for index in row.indices {
                let size = subviews[index].sizeThatFits(.unspecified)
                subviews[index].place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }

    private struct Row { var indices: [Int] = []; var width: CGFloat = 0; var height: CGFloat = 0 }

    private func arrange(width: CGFloat, subviews: Subviews) -> [Row] {
        var rows: [Row] = [Row()]
        for index in subviews.indices {
            let size = subviews[index].sizeThatFits(.unspecified)
            let extra = rows[rows.count - 1].indices.isEmpty ? size.width : size.width + spacing
            if rows[rows.count - 1].width + extra > width, !rows[rows.count - 1].indices.isEmpty {
                rows.append(Row())
            }
            let gap: CGFloat = rows[rows.count - 1].indices.isEmpty ? 0 : spacing
            rows[rows.count - 1].indices.append(index)
            rows[rows.count - 1].width += size.width + gap
            rows[rows.count - 1].height = max(rows[rows.count - 1].height, size.height)
        }
        return rows.filter { !$0.indices.isEmpty }
    }
}
