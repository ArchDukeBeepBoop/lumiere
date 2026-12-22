import Foundation

/// Black: the dark theme on true black, for OLED screens, where a black pixel
/// is an unlit one. Always dark, and never see-through — glass would put the
/// desktop where the black should be.
///
/// Built like Paper (see `PaperTheme`): a map from the standard dark value to
/// its black one, applied where every palette colour resolves. The page and the
/// chrome go to black; panels and borders to neutral greys a step apart, so
/// a card still reads as a card; text loses the navy cast. The greys are the
/// cinema's warm ones (IDENTITY.md §2), a step apart as before. Anything not listed
/// keeps its dark value.
public enum BlackTheme {
    public static let black = "black"

    public static var isOn: Bool {
        UserDefaults.standard.string(forKey: PaperTheme.storageKey) == black
    }

    /// Standard dark value → black value.
    public static let ink: [UInt32: UInt32] = [
        0x13162A: 0x000000, // canvas, and what sits on the accent
        0x191C33: 0x000000, // chrome: the sidebar is black too
        0x21253F: 0x121110, // surface
        0x2D3150: 0x1D1B18, // surfaceRaised
        0x343957: 0x2B2825, // border
        0x484D6E: 0x3F3B36, // borderStrong
        0x393E5A: 0x35312C, // badgeNeutralBorder
        0xF3F4FA: 0xF4F1EC, // textPrimary
        0xADB0C6: 0xB4ADA3, // textSecondary
        0x8A8EA8: 0x8C857B, // textMuted
        0x585C78: 0x5A554E, // textDisabled
    ]

    public static func map(_ dark: UInt32) -> UInt32 { ink[dark] ?? dark }

    /// Inside the private room, whose palette tints every colour: on Black the
    /// room tints Black's values, and what Black made true black stays black —
    /// the room's tint lifted it to a warm grey, so the page was not black
    /// while the room was open.
    public static func inRoom(_ dark: UInt32, room: (UInt32) -> UInt32) -> UInt32 {
        let black = map(dark)
        return black == 0x000000 ? black : room(black)
    }

    /// Whether a theme lets the window be see-through: Standard only.
    public static func allowsGlass(_ theme: String) -> Bool {
        theme != PaperTheme.paper && theme != black
    }
}
