import Foundation

/// The standard look since the identity change (IDENTITY.md §2): the room
/// where films are shown — warm black, not navy — and, in light mode, the
/// printed programme: white paper, near-black ink.
///
/// Built like `BlackTheme`: a map from the values written in `Theme.Palette`
/// to the cinema's, applied where every colour resolves, so Paper, Black, the
/// private room and the accents keep keying on the values they always have.
/// "Navy" in Settings › Look turns it off and the palette is what it was.
public enum CinemaTheme {
    /// The theme choice that keeps the old navy dark.
    public static let navy = "navy"

    public static var isOn: Bool {
        UserDefaults.standard.string(forKey: PaperTheme.storageKey) != navy
    }

    /// Standard dark value → the room's.
    public static let room: [UInt32: UInt32] = [
        0x13162A: 0x121110, // canvas, and what sits on the accent
        0x191C33: 0x181715, // chrome
        0x21253F: 0x211F1C, // surface
        0x2D3150: 0x2C2925, // surfaceRaised
        0x343957: 0x3A3631, // border
        0x484D6E: 0x4F4A43, // borderStrong
        0x393E5A: 0x3A3631, // badgeNeutralBorder
        0xF3F4FA: 0xF4F1EC, // textPrimary
        0xADB0C6: 0xB4ADA3, // textSecondary
        0x8A8EA8: 0x8C857B, // textMuted
        0x585C78: 0x5A554E, // textDisabled
        0xF2F4F7: 0xF4F1EC, // playButton
        // The badges go quiet: one neutral style, so the lamp is not fighting
        // three other colours (IDENTITY.md §5).
        0xCBC6FF: 0xB4ADA3, 0x9FD8C4: 0xB4ADA3, 0x9FC2E8: 0xB4ADA3,
        0x3A3670: 0x3A3631, 0x2A5044: 0x3A3631, 0x294159: 0x3A3631,
        // "New" in the lamp, not a second orange beside it.
        0xF08A2E: 0xF0B25C,
    ]

    /// Standard light value → the programme's.
    public static let programme: [UInt32: UInt32] = [
        0xF2F2F4: 0xF4F3F1, // chrome
        0xF5F5F7: 0xF6F5F3, // surface
        0xE9E9EE: 0xEBE9E5, // surfaceRaised
        0xD9D9DE: 0xDEDBD6, // border
        0xB6B6BE: 0xBAB5AD, // borderStrong
        0x1D1D1F: 0x1A1917, // textPrimary, playButton
        0x5C5C63: 0x5E5A54, // textSecondary
        // Darker than the old grey, which was 3.6:1 on white and failed AA.
        0x86868C: 0x716C65, // textMuted
        0xB0B0B8: 0xB3AEA6, // textDisabled
        0x4B3FA0: 0x5E5A54, 0x1B6349: 0x5E5A54, 0x1A5486: 0x5E5A54, // badges
        0xC9C5F2: 0xDEDBD6, 0x9CD2BD: 0xDEDBD6, 0xA3C6E6: 0xDEDBD6,
        0xF07B22: 0xA65A12, // unwatched
    ]

    public static func dark(_ hex: UInt32) -> UInt32 { isOn ? room[hex] ?? hex : hex }
    public static func light(_ hex: UInt32) -> UInt32 { isOn ? programme[hex] ?? hex : hex }
}

/// WCAG contrast between two sRGB colours, for the guards on the palette.
public enum Contrast {
    public static func ratio(_ a: UInt32, _ b: UInt32) -> Double {
        func luminance(_ hex: UInt32) -> Double {
            let channel = { (shift: UInt32) -> Double in
                let c = Double((hex >> shift) & 0xFF) / 255
                return c <= 0.03928 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
        let (x, y) = (luminance(a), luminance(b))
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }
}
