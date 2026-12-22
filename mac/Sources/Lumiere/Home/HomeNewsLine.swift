import SwiftUI

/// The curator's line under the hero. See `HomeModel.heroNote`.
struct HomeNewsLine: View {
    let text: String?

    var body: some View {
        if let text {
            Text(text)
                .font(Theme.Font.voiceHero)
                .foregroundStyle(Theme.Palette.textSecondary)
                .padding(.horizontal, Theme.Space.shelfInset)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
