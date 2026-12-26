import SwiftUI
import LumiereKit

/// The card each library's titles are drawn on, on Home. See `CardStyle`.
struct LibraryCardsCard: View {
    let libraries: [LibraryRecord]
    @AppStorage(Preference.cardStyles.name) private var stored = Preference.cardStyles.defaultValue

    private var shown: [LibraryRecord] {
        libraries.filter { $0.holdsPlayableVideo && $0.collectionType != "boxsets" }
    }

    var body: some View {
        if !shown.isEmpty {
            SettingsCard(title: "Library Cards", icon: "rectangle.on.rectangle",
                         subtitle: "What each library's titles look like on Home") {
                ForEach(shown, id: \.id) { library in
                    Picker(library.name, selection: choice(library.id)) {
                        Text("Automatic").tag(CardStyle?.none)
                        ForEach(CardStyle.choices, id: \.self) { Text($0.name).tag(CardStyle?.some($0)) }
                    }
                }
                SettingsNote("Automatic picks a manga volume for anime, a cel for anime films, a tape for series and a ticket for films. Collections are always box sets.")
            }
        }
    }

    private func choice(_ id: String) -> Binding<CardStyle?> {
        Binding { CardStyle.picked(id, in: stored) } set: { stored = CardStyle.storing($0, for: id, in: stored) }
    }
}
