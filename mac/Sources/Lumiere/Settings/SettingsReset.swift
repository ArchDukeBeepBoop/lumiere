import SwiftUI
import LumiereKit

/// "This section differs from how Lumiere comes" — a dot by the heading — and
/// one Reset that puts it back.
///
/// Settings is large enough that what you changed months ago is invisible:
/// a section looks the same whether you have tuned it or not. The dot says
/// which sections carry your choices, and Reset is the way back without
/// remembering what each default was.
struct SettingsResettable: ViewModifier {
    /// Each key and the value it starts at.
    let defaults: [String: Any]
    @State private var isChanged = false

    func body(content: Content) -> some View {
        content
            .overlay(alignment: .topTrailing) {
                if isChanged {
                    HStack(spacing: Theme.Space.xs) {
                        Circle().fill(Theme.Palette.accent).frame(width: 6, height: 6)
                            .help("Changed from how Lumiere comes")
                        Button("Reset") { reset() }
                            .buttonStyle(.link)
                            .font(Theme.Font.caption)
                    }
                    .padding(.top, Theme.Space.lg)
                    // Clear of a collapsed section's chevron, which sits in this
                    // corner: at `sm` the "Reset" ran into it on Playback › Seeking.
                    .padding(.trailing, Theme.Space.xxl)
                }
            }
            .onAppear { isChanged = changed() }
            .onReceive(NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification)) { _ in
                let now = changed()
                if now != isChanged { isChanged = now }
            }
    }

    private func changed() -> Bool {
        defaults.contains { key, value in
            guard let stored = UserDefaults.standard.object(forKey: key) else { return false }
            return !(stored as AnyObject).isEqual(value)
        }
    }

    private func reset() {
        for key in defaults.keys { UserDefaults.standard.removeObject(forKey: key) }
    }
}

extension View {
    func resettable(_ defaults: [String: Any]) -> some View {
        modifier(SettingsResettable(defaults: defaults))
    }
}

/// The defaults of the sections that carry `.resettable`, in one place.
enum SettingsDefaults {
    static var home: [String: Any] { [
        "homeLayout": HomeLayout.classic.rawValue,
        Preference.showsAllShelves.name: Preference.showsAllShelves.defaultValue,
        Preference.latestIncludesVideos.name: Preference.latestIncludesVideos.defaultValue,
        Preference.mergesUpNext.name: Preference.mergesUpNext.defaultValue,
        Preference.shufflePlaysAtOnce.name: Preference.shufflePlaysAtOnce.defaultValue,
        Preference.changeCheckSeconds.name: Preference.changeCheckSeconds.defaultValue,
        Preference.collectionDefaultOrder.name: Preference.collectionDefaultOrder.defaultValue,
        Preference.hidesSingleFilmCollections.name: Preference.hidesSingleFilmCollections.defaultValue,
        Preference.homeShowsBackdrop.name: Preference.homeShowsBackdrop.defaultValue,
        Preference.homeFollowsHover.name: Preference.homeFollowsHover.defaultValue,
        Preference.homeVariedShelves.name: Preference.homeVariedShelves.defaultValue,
        Preference.cardStyles.name: Preference.cardStyles.defaultValue,
        Preference.curatorNotes.name: Preference.curatorNotes.defaultValue,
        Preference.programmeLabels.name: Preference.programmeLabels.defaultValue,
        Preference.houseLights.name: Preference.houseLights.defaultValue,
        Preference.screensaverMinutes.name: Preference.screensaverMinutes.defaultValue,
    ] }
    static var computer: [String: Any] { [
        Preference.remembersRecentFiles.name: Preference.remembersRecentFiles.defaultValue,
        Preference.opensComputerWhenOffline.name: Preference.opensComputerWhenOffline.defaultValue,
    ] }
    static var room: [String: Any] { [
        Preference.roomRequiresUnlock.name: Preference.roomRequiresUnlock.defaultValue,
        Preference.roomLockMinutes.name: Preference.roomLockMinutes.defaultValue,
        Preference.roomUsesOwnTheme.name: Preference.roomUsesOwnTheme.defaultValue,
        Preference.roomThemeWarm.name: Preference.roomThemeWarm.defaultValue,
        Preference.roomDimsCovers.name: Preference.roomDimsCovers.defaultValue,
        Preference.roomBlocksCapture.name: Preference.roomBlocksCapture.defaultValue,
        Preference.roomBlursCovers.name: Preference.roomBlursCovers.defaultValue,
        Preference.roomBackdropPercent.name: Preference.roomBackdropPercent.defaultValue,
        Preference.roomDamask.name: Preference.roomDamask.defaultValue,
        Preference.roomAmbientGlow.name: Preference.roomAmbientGlow.defaultValue,
        Preference.roomLook.name: Preference.roomLook.defaultValue,
        Preference.roomHidesTitles.name: Preference.roomHidesTitles.defaultValue,
        Preference.roomGlobalHideKey.name: Preference.roomGlobalHideKey.defaultValue,
        Preference.roomMasksNowPlaying.name: Preference.roomMasksNowPlaying.defaultValue,
        Preference.widgetShowsResume.name: Preference.widgetShowsResume.defaultValue,
        Preference.looksUpPrivateLibraries.name: Preference.looksUpPrivateLibraries.defaultValue,
    ] }
    static var player: [String: Any] { [
        Preference.countsMusicPlays.name: Preference.countsMusicPlays.defaultValue,
        Preference.musicEvensVolume.name: Preference.musicEvensVolume.defaultValue,
        Preference.musicKeepsPlaying.name: Preference.musicKeepsPlaying.defaultValue,
        Preference.musicRemembersQueue.name: Preference.musicRemembersQueue.defaultValue,
        Preference.playsFromDisk.name: Preference.playsFromDisk.defaultValue,
        Preference.keepsDiskAwake.name: Preference.keepsDiskAwake.defaultValue,
        Preference.pausesWhileScrubbing.name: Preference.pausesWhileScrubbing.defaultValue,
        Preference.doubleClickSidesSkip.name: Preference.doubleClickSidesSkip.defaultValue,
        Preference.smoothMotion.name: Preference.smoothMotion.defaultValue,
        Preference.videoOffMain.name: Preference.videoOffMain.defaultValue,
        Preference.metalVideo.name: Preference.metalVideo.defaultValue,
        Preference.continuesAcrossSeasons.name: Preference.continuesAcrossSeasons.defaultValue,
        Preference.includesSpecialsInOrder.name: Preference.includesSpecialsInOrder.defaultValue,
        Preference.watchedAtCredits.name: Preference.watchedAtCredits.defaultValue,
        Preference.remembersFlip.name: Preference.remembersFlip.defaultValue,
        Preference.seekLanding.name: Preference.seekLanding.defaultValue,
        Preference.seekStepSeconds.name: Preference.seekStepSeconds.defaultValue,
        Preference.seekLongStepSeconds.name: Preference.seekLongStepSeconds.defaultValue,
        Preference.skipSeconds.name: Preference.skipSeconds.defaultValue,
        Preference.scrollSeeks.name: Preference.scrollSeeks.defaultValue,
        Preference.osdShowsShortcut.name: Preference.osdShowsShortcut.defaultValue,
        Preference.playsNextAutomatically.name: Preference.playsNextAutomatically.defaultValue,
        Preference.showsUpNextStage.name: Preference.showsUpNextStage.defaultValue,
        Preference.stillWatchingAfter.name: Preference.stillWatchingAfter.defaultValue,
        Preference.autoSkipsIntros.name: Preference.autoSkipsIntros.defaultValue,
        Preference.offersRecapSkip.name: Preference.offersRecapSkip.defaultValue,
    ] }
}
