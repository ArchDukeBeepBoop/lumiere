import Foundation
import Synchronization
import LumiereKit

/// The private room's palette: the dark theme with its colour taken out.
///
/// Not a new set of tokens — every colour in the app passes through here while
/// the room is open, and comes out as its own luminance, a shade darker and
/// faintly cool. The gold goes grey with everything else, which is the point:
/// a glance at the screen does not find the app it knows, and the eye always
/// knows which space it is in.
enum RoomTheme {
    nonisolated(unsafe) static var isOn = false

    /// Warm (the default) or the cool grey it began as. Set by `RoomChrome.apply`
    /// from `Preference.roomThemeWarm`; read wherever a colour resolves.
    static let warm = Atomic<Bool>(true)

    static func map(_ hex: UInt32) -> UInt32 { RoomTint.map(hex, warm: warm.load(ordering: .relaxed)) }

}
