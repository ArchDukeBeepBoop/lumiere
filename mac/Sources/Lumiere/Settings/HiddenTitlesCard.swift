import SwiftUI
import LumiereKit

/// Settings › Upkeep › Hidden from Shelves.
struct HiddenTitlesCard: View {
    let app: AppModel
    @State private var hiddenEntries: [LibraryEntry] = []
    @State private var isConfirmingClearHidden = false

    var body: some View {
        SettingsCard(
            title: "Hidden from Shelves",
            icon: "eye.slash",
            accessory: {
                if !hiddenEntries.isEmpty {
                    Button("Forget All") { isConfirmingClearHidden = true }
                        .font(Theme.Font.caption)
                }
            }
        ) {
            if hiddenEntries.isEmpty {
                SettingsNote("Nothing hidden. Right-click a title on Continue Watching or Next Up to remove it from those rows; it is not marked watched.")
            } else {
                ForEach(hiddenEntries) { entry in
                    HStack {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(entry.item.name)
                                .font(Theme.Font.body)
                                .foregroundStyle(Theme.Palette.textPrimary)
                            if let series = entry.item.seriesName {
                                Text(series)
                                    .font(Theme.Font.caption)
                                    .foregroundStyle(Theme.Palette.textMuted)
                            }
                        }
                        Spacer()
                        Button("Unhide") {
                            Task {
                                await app.unhideFromShelves(itemId: entry.item.id)
                                await loadHidden()
                            }
                        }
                        // Unhiding puts it straight back on the shelf it was hidden
                        // from, which is often not what was wanted. Erasing the
                        // history removes the reason it was ever on one.
                        Button("Forget") {
                            Task {
                                await app.clearWatchHistory(itemId: entry.item.id)
                                await loadHidden()
                            }
                        }
                        .labelledHelp("Erase this item's watch history. The file is untouched.")
                    }
                }
            }
        }
        .task { await loadHidden() }
        // Asked first: this erases watch history, and there is no undo for it.
        .confirmationDialog(
            "Forget these items?",
            isPresented: $isConfirmingClearHidden,
            titleVisibility: .visible
        ) {
            Button("Forget \(hiddenEntries.count) Items", role: .destructive) {
                Task {
                    await app.clearHiddenWatchHistory()
                    await loadHidden()
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            // Says what it does to *history* and what it does not do to files,
            // because those are the two things anyone hesitates over here.
            Text("Erases their resume points and watched state, here and on the server. The titles stay in your library.")
        }
    }

    private func loadHidden() async {
        hiddenEntries = await app.hiddenShelfEntries()
    }
}
