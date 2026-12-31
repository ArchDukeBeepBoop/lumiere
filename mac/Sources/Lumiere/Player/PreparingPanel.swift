import SwiftUI
import LumiereKit

/// What the player shows until the first frame, and why it is slow when it is.
struct PreparingPanel: View {
    @State private var isSlow = false

    var body: some View {
        VStack(spacing: Theme.Space.lg) {
            ProgressView().controlSize(.large)
            Text("Preparing…")
                .font(Theme.Font.playerSubtitle)
                .foregroundStyle(Theme.Palette.onPlayerChromeSecondary)
            if isSlow {
                Text("A disk that was asleep can take up to a minute to start.")
                    .font(Theme.Font.playerRow)
                    .foregroundStyle(Theme.Palette.onPlayerChromeSecondary)
            }
        }
        .padding(.horizontal, Theme.Space.xxxl)
        .padding(.vertical, Theme.Space.xxl)
        // The same plate the transport sits on. A bare spinner on black is the
        // one screen that looked like nothing had loaded at all rather than like
        // the app was working.
        .playerSurface(cornerRadius: Theme.Radius.playerGlass)
        .task {
            try? await Task.sleep(for: .seconds(4))
            isSlow = !Task.isCancelled
        }
    }
}
