import SwiftUI
import LumiereKit

/// A line on the front of Library Health, and the way into its page.
struct HealthLine: View {
    let icon: String
    var isProminent = false
    let title: String
    let caption: String
    /// The caption says what changed, not what it means.
    var isNews = false
    let figure: String
    let open: () -> Void
    @State private var isHovering = false

    var body: some View {
        Button(action: open) {
            HStack(spacing: Theme.Space.sm) {
                SettingsIconChip(icon, isProminent: isProminent)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(Theme.Font.body.weight(.medium)).foregroundStyle(Theme.Palette.textPrimary)
                    Text(caption)
                        .font(Theme.Font.caption).lineLimit(1)
                        .foregroundStyle(isNews ? Theme.Palette.accent : Theme.Palette.textMuted)
                }
                Spacer(minLength: Theme.Space.sm)
                Text(figure).font(Theme.Font.body.weight(.medium)).monospacedDigit()
                    .foregroundStyle(Theme.Palette.textSecondary)
                Image(systemName: "chevron.right").font(Theme.Glyph.md(.semibold)).foregroundStyle(Theme.Palette.textMuted)
            }
            .padding(.horizontal, Theme.Space.md)
            .padding(.vertical, Theme.Space.sm)
            .background(isHovering ? Theme.Palette.surfaceRaised : Theme.Palette.surface,
                        in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { isHovering = $0 }
    }
}
