import SwiftUI
import LumiereKit

/// The line under a card's title: its facts, and at the end what it is rated,
/// in the same place on every tile so a shelf can be read down for the best.
struct CardCaption: View {
    let text: String?
    let rating: Double?
    let isLarge: Bool
    @AppStorage(Preference.ratingsOnTiles.name) private var showsRating = Preference.ratingsOnTiles.defaultValue

    var body: some View {
        let stars = showsRating ? Rating.starred(rating) : nil
        if text != nil || stars != nil {
            HStack(spacing: Theme.Space.xs) {
                Text(text ?? "").foregroundStyle(Theme.Palette.textMuted).lineLimit(1)
                Spacer(minLength: 0)
                if let stars {
                    Text(stars).monospacedDigit().foregroundStyle(Theme.Palette.textSecondary).fixedSize()
                        .accessibilityLabel("Rated \(Rating.text(rating) ?? "")")
                }
            }
            .font(isLarge ? Theme.Font.captionLarge : Theme.Font.caption)
        }
    }
}
