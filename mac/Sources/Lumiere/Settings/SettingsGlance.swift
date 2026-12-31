import SwiftUI
import LumiereKit

/// Settings' first page: the rows you keep here, and what changed lately with a way
/// back for each.
struct SettingsGlance: View {
    let show: (Setting) -> Void
    let open: (SettingsPage) -> Void

    @Environment(SettingsStore.self) private var store: SettingsStore
    private var journal: SettingsJournal { .shared }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("At a Glance").font(Theme.Font.hero).foregroundStyle(Theme.Palette.textPrimary)
            Text("Type what you are after in the search field, and change it right there.")
                .font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
        }
        SettingsSection(title: "Kept here") {
            let kept = store.pinned.compactMap(SettingsBook.setting)
            ForEach(kept) { SettingRow($0, showsPlace: true, show: show) }
            SettingsNote(kept.isEmpty ? "Nothing yet. Choose Keep on At a Glance in any setting’s … menu."
                         : "Any setting’s … menu puts it here or takes it off.")
                .padding(.horizontal, Theme.Space.sm)
        }
        SettingsSection(title: "Changed lately") {
            if journal.changes.isEmpty {
                SettingsNote("Nothing yet. Whatever you change, anywhere in Lumiere, is listed here with an Undo.")
                    .padding(Theme.Space.sm)
            }
            ForEach(journal.changes.prefix(8)) { change in
                if let setting = SettingsBook.setting(change.key) { row(change, setting) }
            }
        }
        VStack(spacing: Theme.Space.xs) {
            let count = store.changed.count
            SettingsPageRow(page: .changes, subtitle: "\(count) \(count == 1 ? "setting differs" : "settings differ") from how Lumiere comes") { open(.changes) }
            SettingsPageRow(page: .setupGuide) { open(.setupGuide) }
        }
        Toggle("Show every row on every page", isOn: Binding { store.showsAll } set: { store.setShowsAll($0) })
            .toggleStyle(.switch)
            .controlSize(.small)
            .padding(.horizontal, Theme.Space.sm)
    }

    private func row(_ change: SettingChange, _ setting: Setting) -> some View {
        HStack(spacing: Theme.Space.sm) {
            VStack(alignment: .leading, spacing: 1) {
                Button(setting.label) { show(setting) }.buttonStyle(.plain)
                    .font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                Text("\(setting.describe(change.before)) → \(setting.describe(change.after)) · \(change.at.formatted(.relative(presentation: .named)))")
                    .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted).lineLimit(1)
            }
            Spacer(minLength: Theme.Space.md)
            // Changed again since, to something else: undoing this one would undo that too.
            if store.value(setting) == change.after {
                Button("Undo") { store.set(setting, change.before) }
                    .accessibilityLabel("Undo: \(setting.label) back to \(setting.describe(change.before))")
            }
        }
        .padding(.vertical, Theme.Space.xs)
        .padding(.horizontal, Theme.Space.sm)
    }
}

/// Everything that differs from how Lumiere comes, to be changed or put back.
struct ChangedSettings: View {
    let show: (Setting) -> Void
    @Environment(SettingsStore.self) private var store: SettingsStore

    var body: some View {
        if store.changed.isEmpty { SettingsNote("Everything is as Lumiere comes.") }
        ForEach(SettingsPane.allCases) { pane in
            let changed = pane.settings.filter(store.isChanged)
            if !changed.isEmpty {
                SettingsSection(title: pane.title) { ForEach(changed) { SettingRow($0, show: show) } }
            }
        }
    }
}

/// What the search found: the settings themselves, and the pages.
struct SettingsResults: View {
    let query: String
    let results: [SettingsSearch.Result]
    let show: (Setting) -> Void
    let open: (SettingsPage) -> Void
    let openHealth: (HealthKind) -> Void

    var body: some View {
        Text(results.isEmpty ? "Nothing for “\(query)”" : "“\(query)”")
            .font(Theme.Font.hero).foregroundStyle(Theme.Palette.textPrimary).lineLimit(1)
        if results.isEmpty {
            SettingsNote("Try one plain word, such as “subtitles”, “skip” or “dark”.")
        }
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            ForEach(results) { result in
                switch result {
                case .setting(let setting): SettingRow(setting, showsPlace: true, show: show)
                case .page(let page): SettingsPageRow(page: page) { open(page) }
                case .health(let kind): SettingsPageRow(page: .health, title: kind.title, subtitle: "Library Health", icon: kind.icon) { openHealth(kind) }
                }
            }
        }
    }
}
