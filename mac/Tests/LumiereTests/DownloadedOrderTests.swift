import Foundation
import TestKit
import LumiereKit

/// The Downloaded library's order: under way first, then newest finished, failed last.
@MainActor
func registerDownloadedOrderTests(_ t: TestRunner) {
    t.suite("Downloaded library") { t in
        t.test("in progress first, then newest finished, failed still listed last") {
            let day: TimeInterval = 86_400
            let base = Date(timeIntervalSince1970: 1_800_000_000)
            let records = [
                DownloadRecord(itemId: "old", serverId: "s", state: .complete,
                               requestedAt: base, completedAt: base),
                DownloadRecord(itemId: "broken", serverId: "s", state: .failed, requestedAt: base),
                DownloadRecord(itemId: "new", serverId: "s", state: .complete,
                               requestedAt: base, completedAt: base + day),
                DownloadRecord(itemId: "waiting", serverId: "s", state: .queued, requestedAt: base),
                DownloadRecord(itemId: "going", serverId: "s", state: .downloading, requestedAt: base),
            ]
            t.expectEqual(DownloadedOrder.ordered(records).map(\.itemId),
                          ["going", "waiting", "new", "old", "broken"])
        }
    }
}
