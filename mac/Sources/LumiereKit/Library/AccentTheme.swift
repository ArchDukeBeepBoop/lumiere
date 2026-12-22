import Foundation

/// The accent colour, chosen in Settings › Look — VLC's redesign asked for
/// this in so many words: keep the identity, let people pick the colour.
///
/// The lamp — a projector's warm light — is the default since the identity
/// change (IDENTITY.md §2); Prism, the periwinkle that was, is titled Indigo.
/// The lamp lights the standard look and Black only: Paper keeps its oxblood
/// and the private room its own accent, so there the lamp means Indigo. Like `PaperTheme`, it is a
/// map from the standard values to the chosen ones, applied where every colour
/// is resolved, so no view knows the accent can change.
public enum AccentTheme: String, CaseIterable, Identifiable, Sendable {
    case lamp, prism, gold, blue, purple, pink, red, orange, green, graphite

    public static let storageKey = "accentChoice"

    public var id: String { rawValue }

    public var title: String { self == .prism ? "Indigo" : rawValue.capitalized }

    /// The current choice, read at resolve time.
    public static var current: AccentTheme {
        AccentTheme(rawValue: UserDefaults.standard.string(forKey: storageKey) ?? "") ?? .lamp
    }

    /// Strong (on white), bright (on dark), muted light, muted dark.
    public var values: (strong: UInt32, bright: UInt32, mutedLight: UInt32, mutedDark: UInt32) {
        switch self {
        // Strong is 6.4:1 on white; bright is the icon's own #9296FF.
        // Strong is 5.1:1 on white, bright 10:1 on the room's black.
        case .lamp: return (0xA65A12, 0xF0B25C, 0xF6E3CC, 0x3D2D19)
        case .prism: return (0x4F53C9, 0x9296FF, 0xD6D8FF, 0x2F3268)
        case .gold: return (0x8A6E12, 0xC9A227, 0xE2D3A0, 0x5C4F28)
        case .blue: return (0x0A64C8, 0x3D9BFF, 0xBFD9F5, 0x1E3A5C)
        case .purple: return (0x7A3FB8, 0xB57CF0, 0xDCCAF2, 0x3E2A5A)
        case .pink: return (0xB8195A, 0xFF6FA5, 0xF6C6D8, 0x5C2539)
        case .red: return (0xB8322A, 0xFF6B5E, 0xF4C5BF, 0x5A2622)
        case .orange: return (0xA85400, 0xFF9F2E, 0xF5D6B0, 0x5C3A14)
        case .green: return (0x1E7A3C, 0x4CD27A, 0xC2E8CC, 0x1F4A2C)
        case .graphite: return (0x55555C, 0xAEAEB2, 0xD9D9DE, 0x3A3A3C)
        }
    }

    /// The swatch Settings draws.
    public var swatch: UInt32 { values.bright }

    /// A prism value → the chosen accent's. Anything else passes through.
    /// `lampAllowed` false where the lamp stands down (Paper, the room).
    public static func map(_ hex: UInt32, lampAllowed: Bool = true) -> UInt32 {
        let choice = current
        guard choice != .prism, choice != .lamp || lampAllowed else { return hex }
        let base = AccentTheme.prism.values, mine = choice.values
        switch hex {
        case base.strong: return mine.strong
        case base.bright: return mine.bright
        case base.mutedLight: return mine.mutedLight
        case base.mutedDark: return mine.mutedDark
        default: return hex
        }
    }
}
