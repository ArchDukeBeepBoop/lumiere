import Foundation

/// The level the player opens at, remembered across launches.
///
/// QuickTime does this and it is what anyone expects: a player that starts at
/// full volume every time is one you reach for the slider on before every file.
///
/// Mute is deliberately not remembered. Opening silent with no explanation reads
/// as a broken player, and the fix is a control you have to find first.
///
/// In LumiereKit rather than beside the player so the reading and clamping are a
/// pure function with tests — the player itself needs a running engine to build.
public enum PlayerVolume {

    public static let storageKey = "playerVolume"

    /// What a fresh install opens at. Full, as every player does.
    public static let defaultLevel: Double = 1

    /// The remembered level, clamped.
    ///
    /// A preference file is editable by hand, and a stored 40 would be silence
    /// followed by clipping rather than "loud". Read through `object(forKey:)`
    /// rather than `double(forKey:)` because that returns 0 for a missing key,
    /// and 0 is a level someone can genuinely mean — the two have to stay
    /// distinguishable or muting the app once makes it silent for ever.
    /// The music player's level, kept apart from video's: an album and a film
    /// are not listened to at the same loudness.
    public static let musicStorageKey = "musicVolume"

    public static func remembered(
        in defaults: UserDefaults = .standard, key: String = storageKey
    ) -> Double {
        guard let stored = defaults.object(forKey: key) as? Double else {
            return defaultLevel
        }
        return max(0, min(1, stored))
    }

    public static func remember(_ level: Double, in defaults: UserDefaults = .standard,
                                key: String = storageKey) {
        defaults.set(max(0, min(1, level)), forKey: key)
    }

    /// The gain a slider position means, on the same curve mpv uses.
    ///
    /// mpv maps its volume cubically, so each step of the slider sounds like the
    /// same step. AVPlayer takes the number as a plain amplitude, so the music
    /// player and AVPlayer-played video put nearly all the audible change in the
    /// bottom fifth of the slider and the top half did almost nothing — the same
    /// control behaving differently by which engine happened to play the file.
    /// Everything that hands AVPlayer a volume goes through this.
    public static func gain(forSlider level: Double) -> Float {
        let clamped = max(0, min(1, level))
        return Float(clamped * clamped * clamped)
    }
}
