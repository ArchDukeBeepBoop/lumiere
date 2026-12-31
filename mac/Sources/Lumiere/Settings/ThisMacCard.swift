import SwiftUI
import LumiereKit

/// What this Mac can do, so that a file that plays in software is no mystery.
struct ThisMacCard: View {
    let app: AppModel

    var body: some View {
        SettingsCard(title: "This Mac", icon: "cpu") {
            LabeledContent("Architecture", value: app.capabilities.architecture)
            LabeledContent("H.264", value: app.capabilities.hardwareH264 ? "Hardware" : "Software")
            LabeledContent("HEVC", value: app.capabilities.hardwareHEVC ? "Hardware" : "Software")
            LabeledContent("VP9", value: app.capabilities.hardwareVP9 ? "Hardware" : "Software")
            LabeledContent("AV1", value: app.capabilities.hardwareAV1 ? "Hardware" : "Software")
            LabeledContent(
                "Dolby Vision",
                value: app.capabilities.dolbyVision ? "Native" : "Tone-mapped to HDR10"
            )
            LabeledContent("mpv", value: app.mpvVersion ?? "Not loaded")
            if !app.mpvAvailable {
                Text("Without mpv, whatever Apple’s player cannot open has to be converted by the server.")
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.danger)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}
