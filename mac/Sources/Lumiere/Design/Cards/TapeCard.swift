import SwiftUI
import LumiereKit

/// A series as a video tape half out of its sleeve. The tape winds from the left
/// reel to the right as the show is watched.
struct TapeCard: View {
    let face: CardFace

    var body: some View {
        HStack(spacing: 0) {
            face.poster(showsProgress: false)
                .overlay(alignment: .trailing) {
                    LinearGradient(colors: [.clear, Theme.Palette.onArtwork], startPoint: .leading, endPoint: .trailing)
                        .frame(width: 8)
                }
            VStack(spacing: Theme.Space.sm) {
                label
                window
            }
            .padding(.horizontal, Theme.Space.md)
            .frame(maxWidth: .infinity)
            .frame(height: Theme.Art.ticketHeight - Theme.Art.tapeInset)
            .background(Theme.Palette.tapeShell, in: shell)
            .overlay { shell.stroke(Theme.Palette.onArtworkText.opacity(0.10)) }
        }
    }

    private var shell: UnevenRoundedRectangle {
        UnevenRoundedRectangle(bottomTrailingRadius: Theme.Radius.control, topTrailingRadius: Theme.Radius.control)
    }

    private var label: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            face.heading(Theme.Palette.onLabel, lines: 1)
            face.caption(Theme.Palette.onLabelSoft)
            face.colour.shade(Theme.Art.stripeShade).frame(height: 3)
            face.synopsis(Theme.Palette.onLabelSoft, lines: 3)
        }
        .cardWords(face)
        .padding(.horizontal, Theme.Space.md)
        .padding(.vertical, Theme.Space.sm)
        .frame(maxWidth: .infinity, alignment: .leading)
        .frame(height: Theme.Art.tapeLabelHeight, alignment: .top)
        .background(Theme.Palette.label, in: RoundedRectangle(cornerRadius: Theme.Radius.badge))
    }

    /// A film's own progress, on a library of films drawn as tapes.
    private var share: Double {
        if let counts = face.counts { return counts.share }
        return face.entry.isPlayed ? 1 : face.entry.progress ?? 0
    }

    private var said: String {
        if let counts = face.counts {
            if counts.watched == 0 { return "Not started" }
            return counts.left == 0 ? "Watched" : "\(counts.watched) of \(counts.episodes) watched"
        }
        return face.entry.isPlayed ? "Watched" : face.entry.remainingText ?? ""
    }

    private var window: some View {
        HStack {
            Reel(full: 1 - share)
            Spacer(minLength: 0)
            Text(said).font(Theme.Font.caption).foregroundStyle(Theme.Palette.onArtworkTextMuted)
            Spacer(minLength: 0)
            Reel(full: share)
        }
        .padding(.horizontal, Theme.Space.lg)
        .frame(height: Theme.Art.tapeWindowHeight)
        .background(Theme.Palette.tapeWindow, in: RoundedRectangle(cornerRadius: Theme.Radius.control))
    }
}

/// A reel holding `full` of the tape, 0…1.
private struct Reel: View {
    let full: Double
    private let hub: CGFloat = 20
    private let widest: CGFloat = 46

    var body: some View {
        let wound: CGFloat = hub + 2 + (widest - hub - 2) * CGFloat(full)
        ZStack {
            Circle().fill(Theme.Palette.tapeWound).frame(width: wound, height: wound)
            Circle().fill(Theme.Palette.label).frame(width: hub, height: hub)
            ForEach(0..<6, id: \.self) { tooth in
                Rectangle().fill(Theme.Palette.tapeWindow).frame(width: 2.5, height: 5)
                    .offset(y: -5.5).rotationEffect(.degrees(Double(tooth) * 60))
            }
        }
        .frame(width: widest, height: widest)
    }
}
