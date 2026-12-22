import SwiftUI
import LumiereKit

/// Which libraries stay out of the places you did not ask to see them.
struct PrivateLibrariesCard: View {
    @Bindable var app: AppModel

    /// Mirrors the stored set so a toggle redraws. `AppModel.privateLibraryIds`
    /// reads UserDefaults directly, which `@Observable` cannot see into.
    @State private var selection: Set<String> = []

    private var candidates: [LibraryRecord] {
        app.libraries.filter(\.holdsPlayableVideo)
    }

    var body: some View {
        SettingsCard(
            title: "Private Libraries",
            icon: "eye.slash",
            subtitle: "Kept out of home, search and Continue Watching"
        ) {
            if candidates.isEmpty {
                SettingsNote("No libraries yet.")
            } else {
                ForEach(candidates) { library in
                    Toggle(library.name, isOn: binding(for: library.id))
                        .toggleStyle(.checkbox)
                }
            }

            SettingsNote("Ticked libraries are hidden from Home, search, genres and the sidebar. Nothing is deleted or moved, and watch history is kept.")

            SettingsNote("Private Room in the sidebar opens them with their own Home, until you leave or press ⌃⌘H. Lumiere always starts outside it.")

            RoomSettings()

            // Said out loud rather than implied. The room's lock is Lumiere's
            // door, not the files': a feature that looks like more protection
            // than it is changes what somebody is willing to leave on screen.
            SettingsNote("The lock guards Lumiere, not the files: anyone using this Mac can still reach them in Finder.")
        }
        .resettable(SettingsDefaults.room)
        .task { selection = app.privateLibraryIds }
    }

    private func binding(for id: String) -> Binding<Bool> {
        Binding(
            get: { selection.contains(id) },
            set: { isPrivate in
                if isPrivate { selection.insert(id) } else { selection.remove(id) }
                app.privateLibraryIds = selection
                Task { await app.loadCachedLibraries() }
            }
        )
    }
}
