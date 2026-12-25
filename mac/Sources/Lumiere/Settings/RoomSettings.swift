import SwiftUI
import LumiereKit

/// How the private room behaves. See `AppModel+Room`.
struct RoomSettings: View {
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage(Preference.roomRequiresUnlock.name) private var unlock = Preference.roomRequiresUnlock.defaultValue
    @AppStorage(Preference.roomLockMinutes.name) private var minutes = Preference.roomLockMinutes.defaultValue
    @AppStorage(Preference.roomClosesOnLock.name) private var closesOnLock = Preference.roomClosesOnLock.defaultValue
    @AppStorage(Preference.roomStaleDays.name) private var staleDays = Preference.roomStaleDays.defaultValue
    @AppStorage(Preference.roomUsesOwnTheme.name) private var ownTheme = Preference.roomUsesOwnTheme.defaultValue
    @AppStorage(Preference.roomBlocksCapture.name) private var blocksCapture = Preference.roomBlocksCapture.defaultValue
    @AppStorage(Preference.roomLeavesNoPictures.name) private var leavesNoPictures = Preference.roomLeavesNoPictures.defaultValue
    @AppStorage(Preference.roomThemeWarm.name) private var warm = Preference.roomThemeWarm.defaultValue
    @AppStorage(Preference.roomDimsCovers.name) private var dims = Preference.roomDimsCovers.defaultValue
    @AppStorage(Preference.roomBlursCovers.name) private var blurs = Preference.roomBlursCovers.defaultValue
    @AppStorage(Preference.roomAmbientGlow.name) private var glows = Preference.roomAmbientGlow.defaultValue
    @AppStorage(Preference.roomBackdropPercent.name) private var backdropPercent = Preference.roomBackdropPercent.defaultValue
    @AppStorage(Preference.roomDamask.name) private var damask = Preference.roomDamask.defaultValue
    @AppStorage(Preference.widgetShowsResume.name) private var widget = Preference.widgetShowsResume.defaultValue
    @AppStorage(Preference.roomLook.name) private var look = Preference.roomLook.defaultValue
    @AppStorage(Preference.roomHidesTitles.name) private var hidesTitles = Preference.roomHidesTitles.defaultValue
    @AppStorage(Preference.roomGlobalHideKey.name) private var globalKey = Preference.roomGlobalHideKey.defaultValue
    @AppStorage(Preference.roomMasksNowPlaying.name) private var masksNowPlaying = Preference.roomMasksNowPlaying.defaultValue
    @AppStorage(Preference.looksUpPrivateLibraries.name) private var looksUp = Preference.looksUpPrivateLibraries.defaultValue

    var body: some View {
        Toggle("Ask for Touch ID or your password to open the room", isOn: $unlock)
        Picker("Close the room when Lumiere has been in the background", selection: $minutes) {
            Text("At once").tag(0)
            Text("For 5 minutes").tag(5)
            Text("For 30 minutes").tag(30)
            Text("Never").tag(-1)
        }
        Toggle("Close the room when the Mac sleeps or locks its screen", isOn: $closesOnLock)
        Picker("Continue Watching keeps titles from the last", selection: $staleDays) {
            Text("7 days").tag(7)
            Text("30 days").tag(30)
            Text("90 days").tag(90)
            Text("Forever").tag(0)
        }
        .onChange(of: staleDays) { Task { await app?.homeModel?.refresh("after a room setting") } }
        Picker("Room's Home", selection: $look) {
            Text("Discreet browser").tag(RoomLook.discreet.rawValue)
            Text("Classic (the main Home, greyed)").tag(RoomLook.classic.rawValue)
        }
        Toggle("Hide titles until pointed at", isOn: $hidesTitles)
            .disabled(look != RoomLook.discreet.rawValue)
        Toggle("⌃⌘H hides the room from any app", isOn: $globalKey)
            .onChange(of: globalKey) { RoomHideKey.update(inRoom: app?.isShowingPrivateLibraries == true) }
        Toggle("Control Center shows only “Lumiere”, no title or picture", isOn: $masksNowPlaying)
            .onChange(of: masksNowPlaying) { NowPlaying.shared.update(); MusicNowPlaying.shared.update() }
        Toggle("Give the room its own quieter look", isOn: $ownTheme)
            .onChange(of: ownTheme) { RoomChrome.apply(inRoom: RoomChrome.isOpen) }
        Picker("Its colours", selection: $warm) {
            Text("Warm").tag(true)
            Text("Cool grey").tag(false)
        }
        .disabled(!ownTheme)
        .onChange(of: warm) { RoomChrome.apply(inRoom: RoomChrome.isOpen) }
        Toggle("Keep the room out of screenshots and screen sharing", isOn: $blocksCapture)
        Toggle("Leave none of the room's pictures on this Mac's disk", isOn: $leavesNoPictures)
            .onChange(of: leavesNoPictures) {
                Task { await app?.imagePipeline?.setKeepsPictures(!(leavesNoPictures && RoomChrome.isOpen)) }
            }
        Toggle("Dim private covers until pointed at", isOn: $dims)
            .disabled(blurs)
        Toggle("Blur private covers until pointed at", isOn: $blurs)
        Toggle("Glow from the artwork in the room's dark theme", isOn: $glows)
        Picker("Height of the backdrop on the room's Home", selection: $backdropPercent) {
            Text("Full").tag(100)
            ForEach([80, 60], id: \.self) { Text("\($0)%").tag($0) }
        }
        Toggle("Damask pattern behind the room's pages", isOn: $damask)
        Toggle("Show Continue Watching in desktop widgets", isOn: $widget)
            .onChange(of: widget) { Task { await app?.client?.setWidgetEnabled(widget) } }
        Toggle("Look up private libraries on the movie database", isOn: $looksUp)
            .onChange(of: looksUp) { Task { await app?.applyPrivacy() } }
        SettingsNote("Off, new private titles are named from their filenames and never looked up elsewhere.")
    }
}
