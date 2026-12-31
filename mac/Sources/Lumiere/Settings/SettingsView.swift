import SwiftUI
import LumiereKit

/// Where in Settings to open. See `AppModel.openSettings`.
enum SettingsPlace: Equatable {
    case pane(SettingsPane), page(SettingsPage), setting(String), search(String), health(String)

    /// LUMIERE_SETTINGS=upkeep, LUMIERE_SETTINGS_PAGE="Library Health" or
    /// LUMIERE_SETTINGS_SEARCH=skip (or LUMIERE_HEALTH=MissingEpisodes): for the walkthrough's pictures, which cannot click.
    static var atLaunch: SettingsPlace? {
        let environment = ProcessInfo.processInfo.environment
        if let kind = environment["LUMIERE_HEALTH"] { return .health(kind) }
        if let page = environment["LUMIERE_SETTINGS_PAGE"].flatMap(SettingsPage.init(rawValue:)) { return .page(page) }
        if let words = environment["LUMIERE_SETTINGS_SEARCH"] { return .search(words) }
        return environment["LUMIERE_SETTINGS"].flatMap(SettingsPane.init(rawValue:)).map { .pane($0) }
    }
}

/// Settings: a search that answers with the settings themselves, a first page of what
/// you keep and what changed, and short pages drawn from `SettingsBook`.
struct SettingsView: View {
    @Bindable var app: AppModel
    @State private var store: SettingsStore
    // Not private: the sidebar in SettingsView+Sidebar.swift reads these.
    @State var pane = SettingsPane.start
    @State var page: SettingsPage?
    @State var query = ""
    @State private var unfolded: Set<String> = []
    /// The row a search result or a link pointed at: scrolled to, and washed for a moment.
    @State private var highlight: String?

    init(app: AppModel) {
        self.app = app
        _store = State(initialValue: SettingsStore(app: app))
    }

    var results: [SettingsSearch.Result] { SettingsSearch.matches(query) }

    var body: some View {
        HStack(spacing: 0) {
            sidebar
            Divider()
            detail
        }
        .background(Theme.Palette.canvas)
        .tint(Theme.Palette.accent)
        .environment(store)
        .environment(\.settingsHighlight, highlight)
        .onReceive(NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification).receive(on: RunLoop.main)) { _ in
            store.read()
        }
        .onAppear { if let place = SettingsPlace.atLaunch { go(to: place) } }
        .onChange(of: app.settingsPlace, initial: true) {
            guard let place = app.settingsPlace else { return }
            app.settingsPlace = nil
            go(to: place)
        }
    }

    // MARK: Getting about

    func go(to place: SettingsPlace) {
        query = ""
        switch place {
        case .pane(let to): (pane, page) = (to, nil)
        case .page(let to): open(to)
        case .search(let words): query = words
        case .health(let kind):
            open(.health)
            HealthDesk.shared.isPlanning = kind == "Plan"
            HealthDesk.shared.place = kind == "Plan" ? nil : kind == "Ignored" ? .ignored : kind == "Smaller" ? .smaller : .kind(kind)
            // The demo's own comparison, for a picture of the sheet.
            if DemoFixtures.isEnabled, ProcessInfo.processInfo.environment["LUMIERE_COMPARE"] != nil {
                HealthDesk.shared.comparing = LibraryHealthIssue.demo.first { $0.kind == kind }?.samples.first
            }
        case .setting(let key): if let setting = SettingsBook.setting(key) { show(setting) }
        }
    }

    private func open(_ to: SettingsPage) {
        if to == .setupGuide { app.isShowingSetupGuide = true; return }
        HealthDesk.shared.place = nil
        (query, pane, page) = ("", to.pane, to)
    }

    private func show(_ setting: Setting) {
        (query, pane, page) = ("", SettingsBook.pane(of: setting.key) ?? .start, nil)
        highlight = setting.key
        Task {
            try? await Task.sleep(for: .seconds(2.5))
            if highlight == setting.key { highlight = nil }
        }
    }

    // MARK: The page

    private var detail: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.Space.xl) { shown }
                    .frame(maxWidth: 640, alignment: .leading)
                    .padding(Theme.Space.xxl)
                    .frame(maxWidth: .infinity, alignment: .top)
            }
            // A new page starts at its top.
            .id("\(pane.rawValue)/\(page?.rawValue ?? "")/\(query.isEmpty)/\(page == .health ? HealthDesk.shared.place.hashValue : 0)")
            .frame(maxWidth: .infinity)
            .background(Theme.Palette.canvas)
            .stepsBack(while: page != nil || !query.isEmpty) {
                if query.isEmpty { page = nil } else { query = "" }
            }
            .onChange(of: highlight) {
                guard let highlight else { return }
                Task {
                    // A beat, for the new page to lay its rows out.
                    try? await Task.sleep(for: .milliseconds(80))
                    withAnimation(Theme.Motion.hover) { proxy.scrollTo(highlight, anchor: .center) }
                }
            }
        }
    }

    @ViewBuilder
    private var shown: some View {
        if !query.trimmingCharacters(in: .whitespaces).isEmpty {
            SettingsResults(query: query, results: results, show: show, open: open) { go(to: .health($0.id)) }
        } else if let page {
            // A page inside Library Health has a heading of its own.
            if page != .health || HealthDesk.shared.place == nil {
                SettingsBackLink(page.pane.title) { self.page = nil }
                VStack(alignment: .leading, spacing: 2) {
                    Text(page.title).font(Theme.Font.hero).foregroundStyle(Theme.Palette.textPrimary)
                    Text(page.subtitle).font(Theme.Font.body).foregroundStyle(Theme.Palette.textSecondary)
                }
            }
            SettingsPageView(page: page, app: app, show: show)
                .environment(\.settingsPageTitle, page.title)
        } else if pane == .start {
            SettingsGlance(show: show, open: open)
        } else {
            SettingsPaneView(pane: pane, unfolded: $unfolded, open: open)
        }
    }
}
