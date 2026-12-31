import SwiftUI
import LumiereKit

/// One setting: its name, its control, and one line on what it does. The same row on
/// its page, in the search results and on the first page.
struct SettingRow: View {
    let setting: Setting
    /// Says where the setting lives, where that is not plain from the page.
    var showsPlace = false
    var show: ((Setting) -> Void)?

    @Environment(SettingsStore.self) private var store: SettingsStore
    @Environment(\.settingsHighlight) private var highlight
    @State private var isHovering = false

    init(_ setting: Setting, showsPlace: Bool = false, show: ((Setting) -> Void)? = nil) {
        self.setting = setting
        self.showsPlace = showsPlace
        self.show = show
    }

    var body: some View {
        let blocker = store.blocker(setting)
        VStack(alignment: .leading, spacing: Theme.Space.xxs) {
            HStack(spacing: Theme.Space.sm) {
                Text(setting.label)
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                if store.isChanged(setting) {
                    Circle().fill(Theme.Palette.accent).frame(width: 6, height: 6)
                        .help("You changed this. Lumiere comes with \(setting.describe(setting.fallback)).")
                        .accessibilityLabel("Changed")
                }
                Spacer(minLength: Theme.Space.md)
                SettingControl(setting: setting)
                    .disabled(blocker != nil)
                more.opacity(isHovering ? 1 : 0.35)
            }
            if let words = blocker ?? setting.note(for: store.value(setting)) ?? (setting.help.isEmpty ? nil : setting.help) {
                SettingsExplanation(words)
            }
            if showsPlace, let place { Button(place) { show?(setting) }.buttonStyle(.plain).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted) }
        }
        .padding(.vertical, Theme.Space.sm)
        .padding(.horizontal, Theme.Space.sm)
        .background(highlight == setting.key ? Theme.Palette.accent.opacity(0.1) : .clear,
                    in: RoundedRectangle(cornerRadius: Theme.Radius.control))
        .contentShape(Rectangle())
        .onHover { isHovering = $0 }
        .contextMenu { menu }
        .id(setting.key)
    }

    private var place: String? {
        guard let pane = SettingsBook.pane(of: setting.key), let group = SettingsBook.group(of: setting.key) else { return nil }
        return "\(pane.title) › \(group)"
    }

    private var more: some View {
        Menu { menu } label: { Image(systemName: "ellipsis") }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .accessibilityLabel("More for \(setting.label)")
    }

    @ViewBuilder
    private var menu: some View {
        let isPinned = store.pinned.contains(setting.key)
        Button(isPinned ? "Remove from At a Glance" : "Keep on At a Glance", systemImage: isPinned ? "pin.slash" : "pin") {
            store.togglePin(setting)
        }
        if store.isChanged(setting) {
            Button("Reset to “\(setting.describe(setting.fallback))”", systemImage: "arrow.uturn.backward") { store.reset([setting]) }
        }
        if let other = RoomPreferences.otherRoomsValue(of: setting), other != store.value(setting) {
            Button("Use in Both Rooms", systemImage: "rectangle.on.rectangle") { RoomPreferences.useInBothRooms(setting) }
        }
        Divider()
        Text(RoomPreferences.keys.contains(setting.key) ? "Each room has its own" : "Shared by both rooms")
        if let change = SettingsJournal.shared.changes.first(where: { $0.key == setting.key }) {
            Text("Was \(setting.describe(change.before)) until \(change.at.formatted(.relative(presentation: .named)))")
        }
    }
}

/// A row by its key, for a page about the same thing as the setting.
struct StoredSettingRow: View {
    let key: String
    init(_ key: String) { self.key = key }

    var body: some View {
        if let setting = SettingsBook.setting(key) { SettingRow(setting) }
    }
}

/// The control for whatever a setting holds.
struct SettingControl: View {
    let setting: Setting
    @Environment(SettingsStore.self) private var store: SettingsStore
    @State private var typed = ""
    @FocusState private var isTyping: Bool

    var body: some View {
        control
            .labelsHidden()
            .controlSize(.small)
            .accessibilityLabel(setting.label)
    }

    @ViewBuilder
    private var control: some View {
        switch setting.control {
        case .toggle:
            Toggle(setting.label, isOn: Binding { value == .flag(true) } set: { store.set(setting, .flag($0)) })
                .toggleStyle(.switch)
        case .choices(let choices):
            Picker(setting.label, selection: Binding { value } set: { store.set(setting, $0) }) {
                ForEach(choices, id: \.value) { Text($0.title).tag($0.value) }
                // A figure set by an earlier version, or by hand, is shown and not replaced.
                if !choices.contains(where: { $0.value == value }) { Text(value.words).tag(value) }
            }
            .controlSize(.regular)
            .fixedSize()
        case .stepper(let range, let step, _):
            HStack(spacing: Theme.Space.xs) {
                figure
                Stepper(setting.label, value: Binding { whole } set: { store.set(setting, .whole($0)) }, in: range, step: step)
            }
        case .slider(let range, let isReversed):
            HStack(spacing: Theme.Space.sm) {
                Slider(value: Binding {
                    isReversed ? range.upperBound + range.lowerBound - number : number
                } set: {
                    store.set(setting, .number(isReversed ? range.upperBound + range.lowerBound - $0 : $0))
                }, in: range)
                .frame(width: 160)
                figure.frame(width: 40, alignment: .trailing)
            }
        case .text(let prompt):
            TextField(prompt, text: $typed)
                .textFieldStyle(.roundedBorder)
                .controlSize(.regular)
                .frame(width: 120)
                .focused($isTyping)
                .onSubmit(keep)
                .onChange(of: isTyping) { if !isTyping { keep() } }
                .onChange(of: value, initial: true) { typed = text }
                .onDisappear(perform: keep)
        case .swatches:
            AccentSwatches(choice: text) { store.set(setting, .text($0)) }
        case .elsewhere(let place):
            HStack(spacing: Theme.Space.sm) {
                Text(place).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                if store.isChanged(setting) {
                    Button("Reset") { store.reset([setting]) }.settingsLink()
                }
            }
        }
    }

    private var value: SettingValue { store.value(setting) }
    private var whole: Int { if case .whole(let figure) = value { figure } else { 0 } }
    private var number: Double { if case .number(let figure) = value { figure } else { 0 } }
    private var text: String { if case .text(let text) = value { text } else { "" } }

    private var figure: some View {
        Text(setting.describe(value))
            .font(Theme.Font.body.monospacedDigit())
            .foregroundStyle(Theme.Palette.textSecondary)
    }

    /// Emptied, it goes back to how Lumiere comes.
    private func keep() {
        let words = typed.trimmingCharacters(in: .whitespaces)
        store.set(setting, words.isEmpty ? setting.fallback : .text(words))
    }
}

/// A row of swatches, as System Settings draws its own accent choice.
private struct AccentSwatches: View {
    let choice: String
    let pick: (String) -> Void

    var body: some View {
        HStack(spacing: Theme.Space.xs) {
            ForEach(AccentTheme.allCases) { accent in
                let selected = choice == accent.rawValue
                Button { pick(accent.rawValue) } label: {
                    Circle()
                        .fill(Color(hex: accent.swatch))
                        .frame(width: 18, height: 18)
                        .overlay(Circle().strokeBorder(Theme.Palette.borderStrong, lineWidth: 0.5))
                        .overlay { if selected { Circle().fill(Theme.Palette.canvas).frame(width: 6, height: 6) } }
                        .padding(2)
                        .overlay(Circle().strokeBorder(selected ? Theme.Palette.textSecondary : .clear, lineWidth: 1.5))
                }
                .buttonStyle(.plain)
                .labelledHelp(accent.title)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
    }
}
