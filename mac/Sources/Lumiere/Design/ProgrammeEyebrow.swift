import SwiftUI
import LumiereKit

extension EnvironmentValues {
    /// The programme label for the shelf being drawn. See `ProgrammeLabel`.
    @Entry var programmeLabel: String?
}

/// A programme label: small condensed capitals, tracked, in the lamp.
struct ProgrammeEyebrow: View {
    let text: String
    var onArtwork = false

    var body: some View {
        Text(text)
            .font(Theme.Font.programmeLabel)
            .tracking(1.3)
            .foregroundStyle(onArtwork ? Theme.Palette.accentOnArtwork : Theme.Palette.accent)
            .accessibilityHidden(true)
    }
}

extension View {
    /// Gives a home section's shelf its programme label.
    func programmeLabel(for section: HomeSection, shown: Bool) -> some View {
        environment(\.programmeLabel, ProgrammeLabel.text(for: section, shown: shown))
    }
}
