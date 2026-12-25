import SwiftUI
import LumiereKit

/// The kind of card a See All page draws. Each kind keeps its own size, because a
/// width that suits a poster is a speck for a still.
enum SeeAllCard {
    case poster, still, frame

    var key: Preference.IntKey {
        switch self {
        case .poster: Preference.seeAllPosterWidth
        case .still: Preference.seeAllStillWidth
        case .frame: Preference.seeAllFrameWidth
        }
    }

    /// Steps that land on the default.
    var widths: ClosedRange<Double> {
        switch self {
        case .poster: 120...320
        case .still: 248...568
        case .frame: 184...444
        }
    }

    static func columns(_ width: Int) -> [GridItem] {
        [GridItem(.adaptive(minimum: CGFloat(width)), spacing: Theme.Space.tileGap, alignment: .top)]
    }
}

/// The top of a See All page: its name, which library to show, and how big the
/// cards are.
struct SeeAllHeader: View {
    let title: String
    let subtitle: String?
    /// Every library on the page, before the choice.
    let sections: [LibraryGrouping.Section]
    @Binding var library: String?
    let card: SeeAllCard

    var body: some View {
        HStack(alignment: .lastTextBaseline, spacing: Theme.Space.md) {
            ShelfTitleCard(title: title, subtitle: subtitle)
            Spacer(minLength: 0)
            SeeAllLibraryPicker(sections: sections, library: $library)
            SeeAllSizeSlider(card: card)
                .padding(.trailing, Theme.Space.shelfInset)
        }
    }
}

/// Absent when there is only one library to choose.
struct SeeAllLibraryPicker: View {
    let sections: [LibraryGrouping.Section]
    @Binding var library: String?

    var body: some View {
        if sections.count > 1 {
            Picker("Library", selection: $library) {
                Text("All libraries").tag(String?.none)
                Divider()
                ForEach(sections) { section in
                    Text("\(section.name) (\(section.entries.count))").tag(String?.some(section.id))
                }
            }
            .labelsHidden()
            .fixedSize()
        }
    }
}

struct SeeAllSizeSlider: View {
    let card: SeeAllCard
    @AppStorage private var width: Int
    @State private var draft: Double

    init(card: SeeAllCard) {
        self.card = card
        _width = AppStorage(wrappedValue: card.key.defaultValue, card.key.name)
        _draft = State(initialValue: Double(card.key.value))
    }

    var body: some View {
        HStack(spacing: Theme.Space.xs) {
            Image(systemName: "square.grid.4x3.fill").font(Theme.Glyph.sm())
            // Stored on release: every stored width decodes the visible pictures again.
            Slider(value: $draft, in: card.widths, step: card == .poster ? 10 : 20) { editing in
                if !editing { width = Int(draft) }
            }
            .frame(width: 90)
            Image(systemName: "square.grid.2x2.fill").font(Theme.Glyph.md())
        }
        .foregroundStyle(Theme.Palette.textMuted)
        .labelledHelp("Card size")
    }
}
