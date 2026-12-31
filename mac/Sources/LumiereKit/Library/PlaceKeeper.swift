import Foundation

/// Holds one scroll view's place: puts a remembered offset back once the
/// content is tall enough, and tells real scrolling from the page moving on
/// its own. Pure, so the rules are tested without a window.
///
/// A page that is redrawn reports offset 0 before anything is in it. Writing
/// that down lost the place after every video.
public struct PlaceKeeper: Sendable, Equatable {
    public enum Step: Sendable, Equatable { case none, record(Double), jump(Double) }

    /// Where the page should be, until it gets there or the reader scrolls.
    public private(set) var target: Double?
    private var isShown = false
    private var y = 0.0
    private var reach = 0.0
    private var settled = 0.0
    private var asked: Double?
    private var jumps = 0
    /// A lazy page changes height as it fills; past this many tries it stays put.
    public static let jumpLimit = 60

    public init() {}

    /// The page appeared, or now shows something else.
    public mutating func begin(at kept: Double?) -> Step {
        isShown = true
        aim(at: max(0, kept ?? 0))
        return step()
    }

    /// The page went away: what its scroll view reports now is not scrolling.
    public mutating func end() { isShown = false }

    /// The scroll view is at `y` and can go as far as `reach`.
    public mutating func moved(to newY: Double, reach newReach: Double) -> Step {
        let oldY = y, oldReach = reach
        y = newY
        reach = max(0, newReach)
        guard isShown else { return .none }
        if target != nil {
            let isOurs = asked.map { abs($0 - y) <= 1 } ?? false
            let isPushed = oldY > reach + 1
            guard abs(reach - oldReach) <= 1, abs(y - oldY) > 1, !isOurs, !isPushed else { return step() }
            // The reader scrolled: that is the place now.
            target = nil
        } else if settled > reach + 1 {
            // The content shrank under the reader: the page is pushed up, now or
            // in the next report.
            aim(at: settled)
            return step()
        }
        settled = min(max(0, y), reach)
        return .record(settled)
    }

    private mutating func aim(at place: Double) {
        target = place
        settled = place
        asked = nil
        jumps = 0
    }

    private mutating func step() -> Step {
        guard let target else { return .none }
        if abs(y - target) <= 1, target <= reach + 1 {
            self.target = nil
            return .none
        }
        let next = min(target, reach)
        guard abs(y - next) > 1, jumps < Self.jumpLimit else { return .none }
        asked = next
        jumps += 1
        return .jump(next)
    }
}
