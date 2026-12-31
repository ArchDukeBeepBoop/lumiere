import SwiftUI
import LumiereKit

/// One page of settings: its groups, with the seldom-used rows folded away, then the
/// lists and tools that have pages of their own.
struct SettingsPaneView: View {
    let pane: SettingsPane
    @Binding var unfolded: Set<String>
    let open: (SettingsPage) -> Void

    @Environment(SettingsStore.self) private var store: SettingsStore
    @Environment(AppModel.self) private var app: AppModel?
    @Environment(\.settingsHighlight) private var highlight
    @State private var isConfirmingReset = false

    var body: some View {
        heading
        if !leadsWithPages { groups }
        pages
        if leadsWithPages { groups }
    }

    /// On the pages of tools, the tools come first. So does which libraries are
    /// private: without it nothing else on that page does anything.
    private var leadsWithPages: Bool { !pane.isChoices || pane == .privacy }

    private var changed: [Setting] { pane.settings.filter(store.isChanged) }

    private var heading: some View {
        HStack(alignment: .top, spacing: Theme.Space.md) {
            SettingsIconChip(pane.icon, size: 40, isProminent: true)
            VStack(alignment: .leading, spacing: 2) {
                Text(pane.title).font(Theme.Font.hero).foregroundStyle(Theme.Palette.textPrimary)
                Text(pane.summary).font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                if app?.isShowingPrivateLibraries == true, pane != .privacy {
                    Label("These are the private room’s own.", systemImage: "lock")
                        .font(Theme.Font.caption).foregroundStyle(Theme.Palette.accent)
                }
            }
            Spacer(minLength: 0)
            if !changed.isEmpty {
                Button("Reset \(changed.count) Changed…") { isConfirmingReset = true }
                    .settingsLink()
                    .confirmationDialog("Put \(pane.title) back to how Lumiere comes?", isPresented: $isConfirmingReset, titleVisibility: .visible) {
                        Button("Reset \(changed.count) \(changed.count == 1 ? "Setting" : "Settings")") { store.reset(changed) }
                        Button("Cancel", role: .cancel) {}
                    } message: {
                        Text(changed.prefix(6).map(\.label).joined(separator: ", ")
                             + (changed.count > 6 ? " and \(changed.count - 6) more." : ".")
                             + " Each can be undone on At a Glance.")
                    }
            }
        }
    }

    private var groups: some View {
        ForEach(pane.groups) { group in
            let id = "\(pane.rawValue)/\(group.title)"
            let isOpen = unfolded.contains(id) || group.settings.contains { $0.key == highlight }
            let rows = group.split(showsAll: store.showsAll || isOpen, isChanged: store.isChanged)
            SettingsSection(title: group.title) {
                ForEach(rows.shown) { SettingRow($0) }
                if rows.folded > 0 {
                    Button(rows.shown.isEmpty ? "Show \(rows.folded) settings" : "\(rows.folded) more") { unfolded.insert(id) }
                        .settingsLink()
                        .padding(.horizontal, Theme.Space.sm)
                } else if unfolded.contains(id), !store.showsAll {
                    Button("Show fewer") { unfolded.remove(id) }
                        .settingsLink()
                        .padding(.horizontal, Theme.Space.sm)
                }
            }
        }
    }

    @ViewBuilder
    private var pages: some View {
        let shown = pane.pages.filter { $0 != .libraryCards || app?.isShowingPrivateLibraries != true }
        if !shown.isEmpty {
            SettingsSection(title: leadsWithPages ? "" : "Lists and more") {
                VStack(spacing: Theme.Space.xs) {
                    ForEach(shown) { page in
                        // Library Health's own verdict, once it has been asked for one.
                        let verdict = page == .health ? HealthDesk.shared.issues.map(HealthPlan.verdict) : nil
                        SettingsPageRow(page: page, subtitle: verdict) { open(page) }
                    }
                }
            }
        }
    }
}

/// A heading, a line above it, and what is under it.
struct SettingsSection<Content: View>: View {
    let title: String
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Rectangle().fill(Theme.Palette.border).frame(height: 1).opacity(0.7)
            if !title.isEmpty {
                Text(title)
                    .font(Theme.Font.sectionHeader)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .padding(.top, Theme.Space.md)
                    .padding(.horizontal, Theme.Space.sm)
            }
            content.padding(.top, title.isEmpty ? Theme.Space.md : Theme.Space.xs)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The way into a page of its own.
struct SettingsPageRow: View {
    let page: SettingsPage
    var title: String?
    var subtitle: String?
    var icon: String?
    let open: () -> Void
    @State private var isHovering = false

    var body: some View {
        Button(action: open) {
            HStack(spacing: Theme.Space.sm) {
                SettingsIconChip(icon ?? page.icon)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title ?? page.title).font(Theme.Font.body.weight(.medium)).foregroundStyle(Theme.Palette.textPrimary)
                    Text(subtitle ?? page.subtitle).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted).lineLimit(1)
                }
                Spacer(minLength: 0)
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
