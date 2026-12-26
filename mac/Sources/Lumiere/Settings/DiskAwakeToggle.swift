import SwiftUI
import LumiereKit

/// See `DiskAwake`.
struct DiskAwakeToggle: View {
    @AppStorage(Preference.keepsDiskAwake.name) private var isOn = Preference.keepsDiskAwake.defaultValue

    var body: some View {
        Toggle("Keep the media disk awake", isOn: $isOn)
        Text("A sleeping hard disk can take half a minute to start. Lumiere wakes it when you open the app and lets it rest when you leave.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
    }
}
