import SwiftUI
import LumiereKit

extension Theme.Motion {
    /// The house lights' animation for a change, or nil for none. See `HouseLights`.
    static func houseLights(_ change: HouseLights.Change, reduceMotion: Bool,
                            enabled: Bool = Preference.houseLights.value) -> Animation? {
        HouseLights.duration(change, reduceMotion: reduceMotion, enabled: enabled)
            .map { Animation.easeInOut(duration: $0) }
    }
}
