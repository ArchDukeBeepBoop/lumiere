import Foundation

/// The private room's palette, as arithmetic. See `RoomTheme` in the app.
public enum RoomTint {
    /// Each colour as its own luminance, tinted. Warm is a shade darker, toward
    /// amber — a lamp-lit room rather than a cold screen; cool keeps the faint blue.
    public static func map(_ hex: UInt32, warm: Bool) -> UInt32 {
        let r = Double((hex >> 16) & 0xFF), g = Double((hex >> 8) & 0xFF), b = Double(hex & 0xFF)
        let y = (0.2126 * r + 0.7152 * g + 0.0722 * b) * (warm ? 0.82 : 0.88)
        let tint: (Double, Double, Double) = warm ? (7, 2, -5) : (-2, 0, 6)
        func channel(_ value: Double) -> UInt32 { UInt32(max(0, min(255, value.rounded()))) }
        return (channel(y + tint.0) << 16) | (channel(y + tint.1) << 8) | channel(y + tint.2)
    }
}

/// How far a private cover is held back. Blurred hides it; dimmed — the gentle
/// step, for anyone who found the blur too much — leaves its shape readable and
/// takes its colour and light down, so a wall of covers is quiet at a glance.
public struct CoverVeil: Equatable, Sendable {
    public var blur: CGFloat = 0, saturation: Double = 1, brightness: Double = 0

    public static let sharp = CoverVeil()
    public static let dimmed = CoverVeil(blur: 3, saturation: 0.3, brightness: -0.22)
    public static let blurred = CoverVeil(blur: 16)

    public static func level(blurs: Bool, dims: Bool, isPrivate: Bool, isHovering: Bool) -> CoverVeil {
        guard isPrivate, !isHovering else { return .sharp }
        return blurs ? .blurred : dims ? .dimmed : .sharp
    }
}

