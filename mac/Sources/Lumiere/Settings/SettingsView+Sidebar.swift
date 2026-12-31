import SwiftUI
import LumiereKit

/// The pages of Settings, and the search above them.
extension SettingsView {
    var sidebar: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("Settings")
                .font(Theme.Font.title)
                .foregroundStyle(Theme.Palette.textPrimary)
                .padding(.horizontal, Theme.Space.md)
                .padding(.top, Theme.Space.xl)
                .padding(.bottom, Theme.Space.md)
            ShelfSearchField(text: $query, placeholder: "Find a setting", matchCount: results.count)
                .padding(.horizontal, Theme.Space.xs)
                .padding(.bottom, Theme.Space.md)
            ForEach(SettingsPane.allCases.filter(\.isChoices)) { row($0) }
            Divider()
                .padding(.vertical, Theme.Space.xs)
                .padding(.horizontal, Theme.Space.sm)
            ForEach(SettingsPane.allCases.filter { !$0.isChoices }) { row($0) }
            Spacer()
        }
        .padding(.horizontal, Theme.Space.sm)
        .frame(width: 232)
        .background(Theme.Palette.chrome)
    }

    private func row(_ item: SettingsPane) -> some View {
        let isSelected = pane == item && query.isEmpty
        return Button { go(to: .pane(item)) } label: {
            HStack(spacing: Theme.Space.sm) {
                SettingsIconChip(item.icon, isProminent: isSelected)
                Text(item.title)
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textPrimary)
                Spacer(minLength: 0)
                if item == .upkeep, LibraryHealthWatch.shared.hasNews {
                    Circle().fill(Theme.Palette.accent).frame(width: 7, height: 7).accessibilityLabel("New in Library Health")
                }
            }
            .padding(Theme.Space.sm)
            .background(isSelected ? Theme.Palette.accent.opacity(0.14) : .clear,
                        in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}
