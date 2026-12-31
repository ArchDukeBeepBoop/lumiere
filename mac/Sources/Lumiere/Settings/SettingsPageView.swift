import SwiftUI
import LumiereKit

/// What is on each page. Built only when the page is open, so a list the server has to
/// answer for is asked for once someone looks.
struct SettingsPageView: View {
    let page: SettingsPage
    @Bindable var app: AppModel
    let show: (Setting) -> Void

    var body: some View {
        if needsServer, app.client == nil || app.repository == nil {
            SettingsNote("Connect to your server to use this.")
        } else {
            content
        }
    }

    private var needsServer: Bool {
        switch page {
        case .changes, .setupGuide, .macServer, .keyboard, .showPresets, .subtitleFonts, .defaultPlayer, .localFolders, .account,
             .providers, .homeTiming, .thisMac, .artworkCache: false
        default: true
        }
    }

    @ViewBuilder
    private var content: some View {
        switch page {
        case .changes: ChangedSettings(show: show)
        case .setupGuide: EmptyView()
        // Each room keeps its own order, of its own libraries.
        case .homeOrder: HomeOrderCard(libraries: app.visibleLibraries) { app.reapplyLibraryOrder() }
        case .libraryCards: if !app.isShowingPrivateLibraries { LibraryCardsCard(libraries: app.visibleLibraries) }
        case .topTen: TopShelvesCard(libraries: app.nameableLibraries, app: app)
        case .recentlyAdded: RecentlyAddedCard(app: app)
        case .shelfContents: ShelfRulesCard(app: app)
        case .pinnedCollections: PinnedCollectionsCard()
        case .keyboard: KeyboardSettingsCard(); FixedKeysCard()
        case .showPresets: ShowPresetsCard()
        case .subtitleFonts: SubtitleFontsCard()
        case .subtitleDownloads: SubtitleProviderCard(app: app)
        case .languages:
            if let repository = app.repository { LibraryLanguageDefaults(repository: repository, libraries: app.nameableLibraries) }
        case .titleOrder: TitleOrderCard(libraries: app.nameableLibraries, onChange: { app.sendFranchiseNaming() })
        case .themes: ThemeCollectionsCard(app: app)
        case .franchises: AnimeFranchisesCard(app: app)
        case .defaultPlayer: DefaultPlayerCard()
        case .privateLibraries: PrivateLibrariesCard(app: app)
        case .discreetArt: DiscreetArtCard(app: app)
        case .macServer: MacServerPage(parts: .shared)
        case .folders:
            SettingsCard(title: page.title) { ServerLibraryEditor(app: app) }
        case .localFolders: LocalFoldersCard(app: app)
        case .schedule: ServerScheduleCard(app: app)
        case .providers: MetadataProvidersCard()
        case .serverMetadata: ServerMetadataCard(app: app)
        case .account: AccountCard(app: app); SignOutCard(app: app)
        case .health: LibraryHealthPage(app: app)
        case .overview: LibraryOverviewCard(app: app)
        case .missingArtwork: MissingArtworkCard(app: app)
        case .offlineArtwork: OfflineArtworkCard(app: app)
        case .artworkCache: ArtworkCacheCard(app: app)
        case .removed: RemovedItemsCard(app: app)
        case .hiddenTitles: HiddenTitlesCard(app: app)
        case .hiddenCollections: HiddenCollectionsCard(app: app)
        case .homeTiming: SettingsCard(title: page.title) { HomeTimingsRows() }
        case .thisMac: ThisMacCard(app: app)
        }
    }
}

private struct SettingsPageTitleKey: EnvironmentKey { static let defaultValue: String? = nil }
private struct SettingsHighlightKey: EnvironmentKey { static let defaultValue: String? = nil }

extension EnvironmentValues {
    /// The page a card is alone on, whose heading already says its name.
    var settingsPageTitle: String? {
        get { self[SettingsPageTitleKey.self] }
        set { self[SettingsPageTitleKey.self] = newValue }
    }
    /// The setting a search result or a link just pointed at.
    var settingsHighlight: String? {
        get { self[SettingsHighlightKey.self] }
        set { self[SettingsHighlightKey.self] = newValue }
    }
}

extension AppModel {
    /// Opens Settings at a place, from a menu or from the thing the setting is about.
    func openSettings(at place: SettingsPlace) {
        settingsPlace = place
        pendingRoute = .settings
    }
}
