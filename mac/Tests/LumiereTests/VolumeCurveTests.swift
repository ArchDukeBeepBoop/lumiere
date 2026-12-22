import Foundation
import TestKit
import LumiereKit

/// One volume curve for every player, so the slider sounds the same whichever
/// engine plays.
@MainActor
func registerVolumeCurveTests(_ t: TestRunner) {
    t.suite("Volume") { t in
        t.test("regression: the slider follows mpv's curve, not a straight line") {
            // Linear put half the slider at half amplitude — barely quieter to the
            // ear — so the top half of the music slider did almost nothing.
            t.expectEqual(PlayerVolume.gain(forSlider: 0.5), 0.125)
            t.expectEqual(PlayerVolume.gain(forSlider: 0), 0)
            t.expectEqual(PlayerVolume.gain(forSlider: 1), 1)
            t.expectEqual(PlayerVolume.gain(forSlider: 1.4), 1, "clamped, never above unity")
        }

        t.test("louder slider, louder sound, all the way up") {
            let steps = stride(from: 0.0, through: 1.0, by: 0.1).map { PlayerVolume.gain(forSlider: $0) }
            t.expect(zip(steps, steps.dropFirst()).allSatisfy { $0 < $1 }, "strictly increasing")
        }

        t.test("regression: music remembers its own level, apart from video's") {
            let defaults = UserDefaults(suiteName: "lumiere.volume.test.\(UUID().uuidString)")!
            t.expectEqual(PlayerVolume.remembered(in: defaults, key: PlayerVolume.musicStorageKey),
                          PlayerVolume.defaultLevel)
            PlayerVolume.remember(0.3, in: defaults, key: PlayerVolume.musicStorageKey)
            PlayerVolume.remember(0.9, in: defaults)
            t.expectEqual(PlayerVolume.remembered(in: defaults, key: PlayerVolume.musicStorageKey), 0.3)
            t.expectEqual(PlayerVolume.remembered(in: defaults), 0.9)
        }
    }
}
