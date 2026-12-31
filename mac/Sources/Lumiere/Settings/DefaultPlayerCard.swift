import SwiftUI
import LumiereKit

/// Lumiere as the Mac's player.
struct DefaultPlayerCard: View {
    @State private var isDefault = DefaultPlayer.isDefault
    @State private var working = false

    var body: some View {
        SettingsCard(title: "Default Player", icon: "desktopcomputer") {
            SettingsRow(label: "In Finder", help: "Double-clicking a video or audio file opens it in Lumiere.") {
                if isDefault {
                    Label("Lumiere", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(Theme.Palette.success)
                } else {
                    Button(working ? "Setting…" : "Make Lumiere the Default") {
                        working = true
                        Task {
                            await DefaultPlayer.makeDefault()
                            isDefault = DefaultPlayer.isDefault
                            working = false
                        }
                    }
                    .disabled(working)
                }
            }
        }
        .onAppear { isDefault = DefaultPlayer.isDefault }
    }
}
