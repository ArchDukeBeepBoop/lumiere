import Foundation

/// A place to start one title from, asked for before the player opens: a
/// moment clicked in On This Computer, or 0 for Start Over. Used once, and
/// only by the title it names.
@MainActor
enum PlayFrom {
    static var pending: (itemId: String, seconds: Double)?

    static func take(_ itemId: String) -> Double? {
        guard let asked = pending, asked.itemId == itemId else { return nil }
        pending = nil
        return asked.seconds
    }
}
