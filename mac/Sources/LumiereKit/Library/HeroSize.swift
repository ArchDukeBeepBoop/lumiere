import Foundation

public extension Preference {
    /// How tall Home's backdrop is in the private room, as a share of the
    /// regular one's height.
    static let roomBackdropPercent = IntKey("roomBackdropPercent", default: 60)
}

/// Home's backdrop, full height or a share of it.
public struct HeroSize: Equatable, Sendable {
    public let aspect, floor, cap: Double

    /// Below this a title block needs its short form to fit.
    public static let compactBelow = 440.0
    /// The least a short title block fits in.
    public static let least = 330.0

    public init(percent: Int, aspect: Double, floor: Double, cap: Double) {
        let share = Double(min(100, max(40, percent))) / 100
        self.aspect = aspect / share
        self.floor = min(floor, max(Self.least, floor * share))
        self.cap = cap * share
    }

    public func height(width: Double) -> Double { min(cap, max(floor, width / aspect)) }
}
