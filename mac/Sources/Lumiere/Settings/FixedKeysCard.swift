import SwiftUI
import LumiereKit

/// The keys every player shares, which stay as they are.
struct FixedKeysCard: View {
    @AppStorage(Preference.seekStepSeconds.name) private var seekStepSeconds = Preference.seekStepSeconds.defaultValue
    @AppStorage(Preference.seekLongStepSeconds.name) private var seekLongStepSeconds = Preference.seekLongStepSeconds.defaultValue
    @AppStorage(Preference.skipSeconds.name) private var skipSeconds = Preference.skipSeconds.defaultValue

    var body: some View {
        SettingsCard(title: "Fixed keys", icon: "keyboard.badge.ellipsis") {
            ForEach(hotKeys, id: \.0) { key, action in
                LabeledContent(action) {
                    Text(key)
                        .font(Theme.Font.timecode)
                        .foregroundStyle(Theme.Palette.textSecondary)
                }
            }
        }
    }

    /// Computed, so the step rows say what Playback › Controls set.
    private var hotKeys: [(String, String)] { [
        ("Space", "Play or pause"),
        ("← / →", "Back or forward \(seekStepSeconds) seconds"),
        ("⇧← / ⇧→", "Back or forward \(seekLongStepSeconds) seconds"),
        ("⌘[ / ⌘]", "Back or forward \(SkipInterval.seconds(stored: skipSeconds)) seconds"),
        ("⌥← / ⌥→", "Previous or next chapter"),
        ("Scroll ← / →", "Seek with the trackpad or wheel"),
        ("↑ / ↓", "Volume up or down"),
        ("0 – 9", "Jump to that tenth of the way"),
        ("⌘B", "Bookmark this moment"),
        ("Esc", "Close the player"),
    ] }
}
