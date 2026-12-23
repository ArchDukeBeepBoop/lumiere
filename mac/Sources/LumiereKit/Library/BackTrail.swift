import Foundation
import Observation

/// What Back does next. A page that steps into things of its own (a folder, an
/// album, a saved search) offers the way out while it is inside one; otherwise
/// Back closes the page on top.
@MainActor
@Observable
public final class BackTrail {
    public static let shared = BackTrail()

    private struct Step {
        let id: UUID
        /// A page opened over the section keeps its own step; a section's own
        /// waits while such a page covers it.
        let isPushed: Bool
        let back: () -> Void
    }

    private var steps: [Step] = []

    public init() {}

    public func offer(_ id: UUID, isPushed: Bool, back: @escaping () -> Void) {
        withdraw(id)
        steps.append(Step(id: id, isPushed: isPushed, back: back))
    }

    public func withdraw(_ id: UUID) {
        if steps.contains(where: { $0.id == id }) { steps.removeAll { $0.id == id } }
    }

    public func canGoBack(pagesOpen: Int) -> Bool { pagesOpen > 0 || step(pagesOpen) != nil }

    public func goBack(pagesOpen: Int, closePage: () -> Void) {
        if let step = step(pagesOpen) { step.back() } else if pagesOpen > 0 { closePage() }
    }

    private func step(_ pagesOpen: Int) -> Step? {
        steps.last { $0.isPushed == (pagesOpen > 0) }
    }
}
