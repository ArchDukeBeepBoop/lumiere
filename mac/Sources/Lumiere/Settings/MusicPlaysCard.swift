import SwiftUI
import LumiereKit

/// Settings › Playback › Music.
struct MusicPlaysCard: View {
    @AppStorage(Preference.countsMusicPlays.name) private var counts = Preference.countsMusicPlays.defaultValue
    @AppStorage(Preference.musicEvensVolume.name) private var evens = Preference.musicEvensVolume.defaultValue
    @AppStorage(Preference.musicKeepsPlaying.name) private var keepsPlaying = Preference.musicKeepsPlaying.defaultValue
    @AppStorage(Preference.musicRemembersQueue.name) private var remembers = Preference.musicRemembersQueue.defaultValue

    var body: some View {
        SettingsCard(title: "Music", icon: "music.note") {
            SettingsRow(label: "Volume",
                        help: "Turns loud songs down to match the rest. Your server measures each song once, the first time you play it.") {
                Toggle("Play every song at the same level", isOn: $evens).toggleStyle(.switch)
            }
            SettingsRow(label: "End of queue",
                        help: "Adds songs from your library that go with the last one. Off, the music stops.") {
                Toggle("Keep playing similar music", isOn: $keepsPlaying).toggleStyle(.switch)
            }
            SettingsRow(label: "Queue",
                        help: "Brings the queue back, paused, when you open Lumiere again.") {
                Toggle("Remember what was playing", isOn: $remembers).toggleStyle(.switch)
            }
            SettingsRow(label: "Plays",
                        help: "Half a song, or four minutes of a long one, counts as played on your server. The Top 10s follow it.") {
                Toggle("Count songs I play", isOn: $counts).toggleStyle(.switch)
            }
        }
    }
}
