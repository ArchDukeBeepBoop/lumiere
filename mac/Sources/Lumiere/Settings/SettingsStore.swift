import SwiftUI
import LumiereKit

/// The settings as Settings shows them: read once, read again when anything changes
/// them, and written in one place so that a change does the same thing wherever it
/// is made, by a switch, a Reset or an Undo.
@MainActor
@Observable
final class SettingsStore {
    private(set) var values: [String: SettingValue] = [:]
    private(set) var pinned: [String] = []
    private(set) var showsAll = false
    @ObservationIgnored weak var app: AppModel?

    init(app: AppModel?) {
        self.app = app
        read()
    }

    /// Writes only what differs: an `@Observable` property redraws whoever reads it.
    func read() {
        let now = Dictionary(uniqueKeysWithValues: SettingsBook.all.map { ($0.key, $0.value()) })
        if now != values { values = now }
        let kept = PinnedSettings.keys()
        if kept != pinned { pinned = kept }
        let all = Preference.settingsShowsAll.value
        if all != showsAll { showsAll = all }
    }

    func value(_ setting: Setting) -> SettingValue { values[setting.key] ?? setting.fallback }
    func isChanged(_ setting: Setting) -> Bool { value(setting) != setting.fallback }
    func blocker(_ setting: Setting) -> String? { SettingsBook.blocker(of: setting, value: value) }
    var changed: [Setting] { SettingsBook.all.filter(isChanged) }

    func set(_ setting: Setting, _ value: SettingValue) {
        guard value != self.value(setting) else { return }
        setting.write(value)
        values[setting.key] = value
        SettingsEffects.run(setting.key, app: app)
    }

    func reset(_ settings: [Setting]) {
        for setting in settings { set(setting, setting.fallback) }
    }

    func togglePin(_ setting: Setting) {
        PinnedSettings.toggle(setting.key)
        read()
    }

    func setShowsAll(_ on: Bool) {
        UserDefaults.standard.set(on, forKey: Preference.settingsShowsAll.name)
        read()
    }
}

/// What a change has to set going beyond being stored. Views that read a setting
/// follow it by themselves; these are the things that do not.
@MainActor
enum SettingsEffects {
    static func run(_ key: String, app: AppModel?) {
        switch key {
        case DockPresence.key: DockPresence.apply(showInDock: DockPresence.showInDock)
        case "appearance":
            (AppearanceSetting(rawValue: UserDefaults.standard.string(forKey: key) ?? "") ?? .auto).apply()
        case Preference.roomStaleDays.name:
            Task { await app?.homeModel?.refresh("after a room setting") }
        case Preference.roomGlobalHideKey.name:
            RoomHideKey.update(inRoom: app?.isShowingPrivateLibraries == true)
        case Preference.roomMasksNowPlaying.name:
            NowPlaying.shared.update()
            MusicNowPlaying.shared.update()
        case Preference.roomUsesOwnTheme.name, Preference.roomThemeWarm.name:
            RoomChrome.apply(inRoom: RoomChrome.isOpen)
        case Preference.roomLeavesNoPictures.name:
            let keeps = !(Preference.roomLeavesNoPictures.value && RoomChrome.isOpen)
            Task { await app?.imagePipeline?.setKeepsPictures(keeps) }
        case Preference.widgetShowsResume.name:
            app?.tellServerWhatIsPrivate()
        case Preference.looksUpPrivateLibraries.name:
            Task { await app?.applyPrivacy() }
        case Preference.remembersRecentFiles.name:
            if !Preference.remembersRecentFiles.value { OpenRecents.clear() }
        default: break
        }
    }
}
