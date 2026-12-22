import Foundation
import TestKit
import LumiereKit

/// Regression: Up Next showing one title some of the time.
///
/// A slow or unreachable server made `nextUpEntries` answer `[]`, the home screen
/// took that as "nothing is next", and the merged Up Next row was left with the
/// one film Continue the Series adds. A failure must be a failure, so the caller
/// can keep what it already shows.
@MainActor
func registerNextUpFailureTests(_ t: TestRunner) async {
    await t.suite("Next Up when the server cannot answer") { t in
        await t.test("an unreachable server throws rather than answering empty") {
            // Port 9 (discard) on loopback: refused at once, no waiting.
            let session = JellyfinSession(
                serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "Test", serverId: "s1",
                userId: "u1", userName: "test", deviceId: "d1"
            )
            let repository = LibraryRepository(
                database: try LibraryDatabase(inMemory: true),
                client: JellyfinClient(session: session, token: "t")
            )
            var threw = false
            do {
                _ = try await repository.nextUpEntries(limit: 5)
            } catch {
                threw = true
            }
            t.expect(threw, "a failed request must not read as an empty Next Up")
        }
    }
}
