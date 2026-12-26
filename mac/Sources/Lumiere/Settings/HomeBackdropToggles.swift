import SwiftUI
import LumiereKit

/// The big artwork across the top of Home — one switch for the library, one
/// for the private room.
struct HomeBackdropToggles: View {
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage(Preference.homeShowsBackdrop.name) private var home = Preference.homeShowsBackdrop.defaultValue
    @AppStorage(Preference.homeFollowsHover.name) private var followsHover = Preference.homeFollowsHover.defaultValue
    @AppStorage(Preference.homeVariedShelves.name) private var varied = Preference.homeVariedShelves.defaultValue
    @AppStorage(Preference.curatorNotes.name) private var notes = Preference.curatorNotes.defaultValue
    @AppStorage(Preference.programmeLabels.name) private var labels = Preference.programmeLabels.defaultValue
    @AppStorage(Preference.houseLights.name) private var houseLights = Preference.houseLights.defaultValue
    @AppStorage(Preference.screensaverMinutes.name) private var screensaver = Preference.screensaverMinutes.defaultValue

    var body: some View {
        Toggle("Show the spotlight at the top of Home", isOn: $home)
        Text("Off, Home opens straight on its shelves. Inside the private room this is "
           + "the room's own setting, separate from the library's.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        Toggle("Change Home's background to the title pointed at", isOn: $followsHover)
        let inRoom = app?.isShowingPrivateLibraries == true
        Toggle(inRoom ? "Contact sheets on some shelves" : "Cards made for each library", isOn: $varied)
        Text(inRoom
            ? "Shows appear as their cover beside their episodes; click a frame to play it. Loose videos appear as two rows of frames. Off, every shelf is posters."
            : "Films appear as tickets, anime as manga volumes, series as video tapes. Shelves that mix libraries take turns with posters. Off, every shelf is posters.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        Toggle("Notes about your library", isOn: $notes)
        Text("One line beside a shelf or under the spotlight, only when it is true. Never in the private room.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        Toggle("Labels over Home's rows", isOn: $labels)
        Text("Small capitals naming each kind of row: Now Showing, Next, New Arrivals.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        Toggle("Dim the room when a film starts", isOn: $houseLights)
        Text("Opening a title dims the sidebar around it, and a film fades up from black. Pointing at the sidebar brings it back.")
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        Picker("Show backdrops when idle on Home", selection: $screensaver) {
            Text("Never").tag(0)
            ForEach([2, 5, 10, 20], id: \.self) { Text("After \($0) minutes").tag($0) }
        }
    }
}
