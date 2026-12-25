import Foundation

/// A damask: a bud and four leaves in an ogee trellis, half-dropped like the
/// woven kind. Drawn from this rather than a picture, so it is ours, sharp at
/// any scale, and one small tile that repeats without a seam.
public enum DamaskPattern {
    /// One repeat, in points.
    public static let width = 192, height = 308

    /// How much thread shows at a point of the tile, 0 to 1.
    public static func thread(x: Double, y: Double) -> Double {
        let w = 0.20, h = 0.32
        let across = x / Double(width), down = y / Double(height)
        var on = 0.0
        for drop in [0.0, 0.5] {
            let cx = across + drop, cy = down + drop
            on = max(on, motif((cx - floor(cx) - 0.5) * w, (cy - floor(cy) - 0.5) * h))
        }
        let trellis = abs(cos(across * 4 * .pi) + cos(down * 4 * .pi))
        return min(1, max(on, step(0.085, 0.045, trellis) * 0.75))
    }

    private static func motif(_ x: Double, _ y: Double) -> Double {
        let soft = 0.0010
        let r = (x * x + y * y).squareRoot(), petals = cos(atan2(x, y) * 6)
        var on = step(0.030 + 0.013 * petals + soft, 0.030 + 0.013 * petals - soft, r)
            - step(0.010 + soft, 0.010 - soft, r) * 0.9
            - step(0.004, 0.002, abs(r - 0.018 - 0.004 * petals)) * 0.8
        for side in [-1.0, 1.0] {
            for end in [-1.0, 1.0] {
                let lx = x * side - 0.034, ly = y * end - 0.050
                let over = lx * cos(0.62) - ly * sin(0.62), along = lx * sin(0.62) + ly * cos(0.62)
                let taper = 1 - (along / 0.036) * (along / 0.036)
                guard taper > 0 else { continue }
                let edge = 0.0135 * taper
                let vein = abs(over) < 0.0011 ? 0.25 : 1
                on = max(on, step(edge + soft, edge - soft, abs(over + 0.006 * sin(along * 60))) * vein)
            }
            let drop = y * side - 0.078
            on = max(on, step(0.0105, 0.0085, (x * x + drop * drop * 0.35).squareRoot()))
        }
        return max(0, on)
    }

    private static func step(_ from: Double, _ to: Double, _ value: Double) -> Double {
        let t = min(1, max(0, (value - from) / (to - from)))
        return t * t * (3 - 2 * t)
    }

    /// The tile as grey and alpha pairs, for a template image.
    public static func pixels(scale: Int) -> [UInt8] {
        let across = width * scale, down = height * scale
        var out = [UInt8](repeating: 0, count: across * down * 2)
        for row in 0..<down {
            for column in 0..<across {
                let on = thread(x: (Double(column) + 0.5) / Double(scale), y: (Double(row) + 0.5) / Double(scale))
                out[(row * across + column) * 2 + 1] = UInt8(on * 255)
            }
        }
        return out
    }
}

public extension Preference {
    /// Damask behind the private room's pages.
    static let roomDamask = Key("roomDamask", default: true)
}
