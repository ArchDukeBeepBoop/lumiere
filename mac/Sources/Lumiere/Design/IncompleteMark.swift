import SwiftUI
import LumiereKit

/// The symbol on a video whose file is not all there. Bottom left, the one corner
/// no other mark uses, and only on the video itself, never on its show.
struct IncompleteMark: View {
    enum Style { case onPicture, inRow }

    let item: ItemRecord
    var style = Style.onPicture
    @AppStorage(Preference.marksIncompleteVideos.name) private var isOn = Preference.marksIncompleteVideos.defaultValue

    var body: some View {
        if isOn, let note = item.incompleteNote {
            symbol
                .help(note)
                .accessibilityElement()
                .accessibilityLabel(note)
        }
    }

    @ViewBuilder
    private var symbol: some View {
        let icon = Image(systemName: "exclamationmark.triangle.fill")
        switch style {
        case .onPicture:
            icon.font(Theme.Glyph.md(.semibold))
                .foregroundStyle(Theme.Palette.onArtworkText)
                .padding(Theme.Space.xs + 1)
                .background(Theme.Palette.onArtworkStrong, in: RoundedRectangle(cornerRadius: Theme.Radius.badge))
                .padding(Theme.Space.sm)
        case .inRow:
            icon.font(Theme.Glyph.sm()).foregroundStyle(Theme.Palette.danger)
        }
    }
}

extension View {
    /// The mark over a picture. Put on before the card is clipped to its shape.
    func incompleteMark(_ item: ItemRecord) -> some View {
        overlay(alignment: .bottomLeading) { IncompleteMark(item: item) }
    }
}
