import Foundation
import TestKit
import LumiereKit

/// The audio filter commands sent to mpv.
@MainActor
func registerAudioFilterPlanTests(_ t: TestRunner) {
    t.suite("Audio filter commands") { t in
        t.test("regression: a filter that is not on is never removed") {
            // Every play removed both filters, on or not, and mpv logged
            // "item label @… not found" twice a play.
            let none = AudioFilterPlan.commands(active: [], wanted: [])
            t.expect(none.isEmpty, "nothing on and nothing wanted sends nothing: \(none)")
        }
        t.test("turning one on adds only it; turning it off removes only it") {
            let on = AudioFilterPlan.commands(active: [], wanted: [AudioFilterPlan.dialogue])
            t.expectEqual(on.map { $0[1] }, ["add"])
            t.expect(on.first?.last?.hasPrefix("@dialogue:lavfi=") == true)
            let off = AudioFilterPlan.commands(active: [AudioFilterPlan.dialogue], wanted: [])
            t.expectEqual(off, [["af", "remove", "@dialogue"]])
        }
        t.test("swapping one for the other removes first, then adds") {
            let swap = AudioFilterPlan.commands(active: [AudioFilterPlan.dialogue], wanted: [AudioFilterPlan.quieter])
            t.expectEqual(swap.map { $0[1] }, ["remove", "add"])
        }
    }
}
