import SwiftUI
import LumiereKit

/// What a library card says, worked out once for whichever object it is drawn as.
@MainActor
struct CardFace {
    let entry: LibraryEntry
    let title: String
    let facts: String?
    let rating: String?
    var counts: ShowCounts?
    var members: [LibraryEntry] = []
    var colour = PosterColour()
    let request: ImageRequest?
    let serverURL: URL
    let pipeline: ImagePipeline
    let isHovering: Bool
    let wordsShown: Bool

    var item: ItemRecord { entry.item }
    var story: String { item.overview ?? "" }

    func poster(width: CGFloat = Theme.Art.cardPosterWidth, height: CGFloat = Theme.Art.ticketHeight,
                showsProgress: Bool = true) -> CardPoster {
        CardPoster(face: self, width: width, height: height, showsProgress: showsProgress)
    }

    /// The facts, and at the end what it is rated.
    func caption(_ colour: Color = Theme.Palette.textSecondary) -> some View {
        HStack(spacing: Theme.Space.xs) {
            Text(facts ?? "").lineLimit(1)
            Spacer(minLength: 0)
            if let rating { Text(rating).monospacedDigit().fixedSize() }
        }
        .font(Theme.Font.captionLarge)
        .foregroundStyle(colour)
    }

    func heading(_ colour: Color = Theme.Palette.textPrimary, lines: Int = 2) -> some View {
        Text(title).font(Theme.Font.ticketTitle).foregroundStyle(colour).lineLimit(lines)
    }

    func synopsis(_ colour: Color = Theme.Palette.textSecondary, lines: Int) -> some View {
        Text(story).font(Theme.Font.captionLarge).foregroundStyle(colour).lineLimit(lines)
    }
}

/// The whole poster, with where you are in it and whether it is new to you.
struct CardPoster: View {
    let face: CardFace
    let width: CGFloat
    let height: CGFloat
    let showsProgress: Bool
    @AppStorage("showsUnwatchedBadges") private var showsUnwatchedBadges = true

    var body: some View {
        Group {
            if let request = face.request {
                RemoteImage(request: request, pipeline: face.pipeline)
            } else {
                GeneratedThumb(title: face.title, subtitle: nil)
            }
        }
        .frame(width: width, height: height)
        .coverHeldBack(libraryId: face.item.libraryId, isHovering: face.isHovering)
        .overlay(alignment: .bottom) { if showsProgress { progress } }
        .overlay(alignment: .topLeading) { unwatched }
        .incompleteMark(face.item)
        .clipped()
    }

    @ViewBuilder
    private var progress: some View {
        if let progress = face.entry.progress {
            ZStack(alignment: .leading) {
                Rectangle().fill(Theme.Palette.onArtwork)
                Rectangle().fill(Theme.Palette.accent).frame(width: width * progress)
            }
            .frame(height: 3)
        }
    }

    /// On the outer edge: a ticket's notch takes the poster's other corner.
    @ViewBuilder
    private var unwatched: some View {
        if showsUnwatchedBadges, face.entry.showsUnwatchedMarker {
            UnwatchedCorner()
                .fill(Theme.Palette.unwatched)
                .frame(width: 22, height: 22)
                .scaleEffect(x: -1)
        }
    }
}

extension View {
    /// Same rule as a poster's title in the private room. See `RoomLook`.
    func cardWords(_ face: CardFace) -> some View {
        multilineTextAlignment(.leading).opacity(face.wordsShown ? 1 : 0)
    }
}
