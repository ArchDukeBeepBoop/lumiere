import SwiftUI
import Observation
import LumiereKit

/// The studios you have starred — "Bones", "Kyoto Animation" — for the
/// Favourites page's Studios row and the star on a studio's wall.
///
/// Kept on this Mac by name. The server has no list of starred studios to read
/// back (people and titles are items it already favourites), and a studio's wall
/// opens by name anyway. Matching ignores case. See `FavouriteStudioList`.
///
/// Each room keeps its own list (`RoomPreferences.keys`), and the row shows
/// only studios with a title in the room: lists written before 2026-12-21 were
/// shared, and hold both rooms' studios.
@MainActor
@Observable
final class FavouriteStudios {
    static let shared = FavouriteStudios()
    static let key = "favouriteStudios"

    private(set) var names: [String] = UserDefaults.standard.stringArray(forKey: key) ?? []

    /// The starred studios that may be shown here.
    private(set) var shown: [String] = []
    private var room = 0

    /// A failed read keeps what is shown, which is this room's: a room change
    /// empties it.
    func load(repository: LibraryRepository?) async {
        let asked = room
        guard let fresh = await repository?.studiosInRoom(names), asked == room else { return }
        shown = fresh
    }

    func clearForRoomChange() {
        room += 1
        shown = []
        names = UserDefaults.standard.stringArray(forKey: Self.key) ?? []
    }

    func contains(_ name: String) -> Bool { FavouriteStudioList.contains(name, in: names) }

    func toggle(_ name: String) {
        names = FavouriteStudioList.toggled(name, in: names)
        UserDefaults.standard.set(names, forKey: Self.key)
    }
}

/// The star beside a studio wall's title.
struct FavouriteStudioButton: View {
    let name: String
    private var store: FavouriteStudios { .shared }

    var body: some View {
        let starred = store.contains(name)
        Button { store.toggle(name) } label: {
            Label(starred ? "Favourite" : "Add to Favourites", systemImage: starred ? "star.fill" : "star")
                .font(Theme.Font.body.weight(.semibold))
                .foregroundStyle(starred ? Theme.Palette.accent : Theme.Palette.textPrimary)
                .padding(.horizontal, Theme.Space.md)
                .padding(.vertical, Theme.Space.sm)
                .background(Theme.Palette.surface, in: Capsule())
        }
        .buttonStyle(.plain)
        .labelledHelp(starred ? "Remove \(name) from Favourites" : "Add \(name) to Favourites")
    }
}

/// Studios on the Favourites page, after Cast & Crew: each opens its wall.
struct FavouriteStudiosRow: View {
    let repository: LibraryRepository
    private var store: FavouriteStudios { .shared }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            if !store.shown.isEmpty {
                ShelfTitleCard(title: "Studios", subtitle: "\(store.shown.count) starred")
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Theme.Space.sm) {
                        ForEach(store.shown, id: \.self) { name in
                            NavigationLink(value: GenreRoute(name: name, isStudio: true)) {
                                Label(name, systemImage: "building.2")
                                    .font(Theme.Font.cardTitle)
                                    .foregroundStyle(Theme.Palette.textPrimary)
                                    .padding(.horizontal, Theme.Space.lg)
                                    .padding(.vertical, Theme.Space.md)
                                    .background(Theme.Palette.surface, in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .contextMenu {
                                Button("Remove from Favourites") { store.toggle(name) }
                            }
                        }
                    }
                    .padding(.horizontal, Theme.Space.xl)
                }
            }
        }
        .task(id: store.names) { await store.load(repository: repository) }
    }
}
