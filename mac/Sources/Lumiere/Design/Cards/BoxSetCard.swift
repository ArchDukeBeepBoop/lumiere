import SwiftUI
import LumiereKit

/// A collection as a box set: its cover, then a spine for each title inside.
struct BoxSetCard: View {
    let face: CardFace

    private var shown: [LibraryEntry] { Array(face.members.prefix(Theme.Art.boxSpines)) }
    private var total: Int { max(face.item.childCount ?? 0, face.members.count) }

    var body: some View {
        HStack(spacing: 0) {
            face.poster()
                .overlay(alignment: .trailing) {
                    LinearGradient(colors: [.clear, Theme.Palette.onArtwork], startPoint: .leading, endPoint: .trailing)
                        .frame(width: 12)
                }
            if !shown.isEmpty {
                HStack(spacing: 1.5) {
                    ForEach(shown) { Spine(entry: $0, serverURL: face.serverURL, pipeline: face.pipeline) }
                }
                .cardWords(face)
                .padding(.horizontal, Theme.Space.sm)
                .frame(maxHeight: .infinity)
                .background(Theme.Palette.tapeWindow)
            }
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                Text(name).font(Theme.Font.ticketTitle).foregroundStyle(Theme.Palette.textPrimary).lineLimit(3)
                    .minimumScaleFactor(0.8)
                Text(count).font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textSecondary)
                if let years { Text(years).font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textSecondary) }
                if !face.story.isEmpty { face.synopsis(lines: 4).padding(.top, Theme.Space.xs) }
                Spacer(minLength: 0)
            }
            .padding(Theme.Space.md)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .cardWords(face)
        }
        .background { face.colour.stock }
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.badge, style: .continuous))
    }

    /// The box already says it is a collection.
    private var name: String {
        let suffix = " Collection"
        return face.title.hasSuffix(suffix) ? String(face.title.dropLast(suffix.count)) : face.title
    }

    private var count: String {
        let films = !face.members.isEmpty && face.members.allSatisfy { $0.item.itemType == .movie }
        return "\(total) \(films ? "film" : "title")\(total == 1 ? "" : "s")"
    }

    /// Only when every title in the box has been read: part of a range is wrong.
    private var years: String? {
        let years = face.members.compactMap(\.item.productionYear)
        guard face.members.count == total, let first = years.min(), let last = years.max() else { return nil }
        return first == last ? String(first) : "\(first) – \(last)"
    }
}

/// One title's spine, coloured by its own poster.
private struct Spine: View {
    let entry: LibraryEntry
    let serverURL: URL
    let pipeline: ImagePipeline
    @State private var colour = PosterColour()
    @Environment(\.displayScale) private var scale

    var body: some View {
        VStack(spacing: Theme.Space.xs) {
            SidewaysTitle(text: entry.item.name, length: Theme.Art.ticketHeight - 48)
            Text(entry.item.productionYear.map { String(format: "’%02d", $0 % 100) } ?? "")
                .font(Theme.Font.badge)
        }
        .foregroundStyle(Theme.Palette.onArtworkText)
        .frame(width: Theme.Art.boxSpine, height: Theme.Art.ticketHeight - Theme.Space.lg)
        .background { Rounded(colour: colour.shade(Theme.Art.spineShade)) }
        .task(id: request) { colour = await PosterColour.read(request, pipeline) }
    }

    /// A thumbnail: only its colour is wanted.
    private var request: ImageRequest? {
        .poster(for: entry, serverURL: serverURL, width: Theme.Art.boxSpine, scale: scale)
    }
}
