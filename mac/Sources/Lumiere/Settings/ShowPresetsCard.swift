import SwiftUI
import LumiereKit

/// What was saved for single shows from the player. See `ShowPreset`.
struct ShowPresetsCard: View {
    @State private var count = ShowPreset.count()

    var body: some View {
        SettingsCard(title: "Show Presets", icon: "slider.horizontal.3") {
            HStack {
                Text(count == 0 ? "No show has a saved preset." : "\(count) \(count == 1 ? "show has" : "shows have") a saved preset.")
                Spacer()
                Button("Forget All") {
                    ShowPreset.removeAll()
                    count = 0
                }
                .disabled(count == 0)
            }
            SettingsNote("Save for This Show, in the player, keeps subtitle timing and place, audio delay, picture and sound for every episode.")
        }
        .onAppear { count = ShowPreset.count() }
    }
}
