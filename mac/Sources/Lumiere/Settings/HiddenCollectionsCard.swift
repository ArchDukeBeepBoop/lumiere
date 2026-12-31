import SwiftUI
import LumiereKit

/// The list of collections Lumiere is keeping out of sight, and the way back.
///
/// Its own card rather than a row in "Hidden from Shelves": that list is about
/// Continue Watching, and this one exists for a different reason entirely — the
/// server re-creating TMDB's film collections after every scan. Someone looking for
/// "why is Ant-Man Collection gone" should find an explanation, not a mixed list.
struct HiddenCollectionsCard: View {
    let app: AppModel
    @State private var hiddenCollections: [HiddenCollection] = []
    @State private var hiddenElsewhere = 0

    var body: some View {
        SettingsCard(
            title: "Hidden Collections",
            icon: "rectangle.stack.badge.minus",
            accessory: {
                if !hiddenCollections.isEmpty {
                    Button("Show All") { Task { await showAllCollections() } }
                        .font(Theme.Font.caption)
                }
            }
        ) {
            if hiddenCollections.isEmpty, hiddenElsewhere == 0 {
                SettingsNote("Nothing hidden. Right-click a collection and choose Hide. Hiding lasts; deleting a scraped collection on the server does not, as the next scan recreates it.")
            } else {
                ForEach(hiddenCollections) { collection in
                    HStack {
                        Text(collection.name)
                            .font(Theme.Font.body)
                            .foregroundStyle(Theme.Palette.textPrimary)
                            .lineLimit(1)
                        Spacer()
                        Button("Show") {
                            Task { await showCollection(collection.id) }
                        }
                        .font(Theme.Font.caption)
                    }
                    .padding(.vertical, 2)
                }
                if hiddenElsewhere > 0 {
                    SettingsNote("\(hiddenElsewhere) more \(hiddenElsewhere == 1 ? "is" : "are") hidden in the \(app.isShowingPrivateLibraries ? "Main" : "Private") Room.")
                }
            }
        }
        .task { await loadHiddenCollections() }
    }

    private func loadHiddenCollections() async {
        guard let repository = app.repository else { return }
        // A failed read keeps the list: it is not an empty one.
        guard let found = try? await repository.hiddenCollections() else { return }
        (hiddenCollections, hiddenElsewhere) = found
    }

    private func showCollection(_ id: String) async {
        guard let repository = app.repository else { return }
        try? await repository.unhideCollection(id: id)
        await loadHiddenCollections()
    }

    private func showAllCollections() async {
        guard let repository = app.repository else { return }
        try? await repository.unhideCollections(ids: hiddenCollections.map(\.id))
        await loadHiddenCollections()
    }
}
