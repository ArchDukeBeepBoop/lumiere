import Foundation
import LumiereKit
import TestKit

/// Tags on every title, each opening what shares it (2026-12-21).
@MainActor
func registerTagTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    await t.suite("Tags") { t in
        t.test("a title's tags are trimmed, de-duplicated ignoring case and capped") {
            let shown = LibraryRepository.displayTags(["Time Loop", " time loop ", "", "Heist", "heist"], limit: 16)
            t.expectEqual(shown, ["Time Loop", "Heist"])
            t.expectEqual(LibraryRepository.displayTags((1...40).map { "t\($0)" }).count, 16)
        }
        // regression (hardening rule 3): a tag page that cannot reach the
        // server must not say "nothing shares this".
        await t.test("regression: an unreachable server is an error, not an empty tag") {
            let session = JellyfinSession(
                serverURL: URL(string: "http://127.0.0.1:1")!, serverName: "Gone", serverId: "s1",
                userId: "u1", userName: "test", deviceId: "d1")
            let repository = LibraryRepository(database: try LibraryDatabase(inMemory: true),
                                               client: JellyfinClient(session: session, token: "t"))
            var threw = false
            do { _ = try await repository.entriesTagged("time loop") } catch { threw = true }
            t.expect(threw, "a failed request must throw rather than answer []")
            t.expect(source("Sources/Lumiere/Home/TagBrowseView.swift").contains("Couldn’t reach the server for this tag"))
        }
        t.test("the tag page reads the room's rule, and the request names the tag") {
            let repo = source("Sources/LumiereKit/Library/LibraryRepository+Tags.swift")
            t.expect(repo.contains("await visible("), "privacy through the shared rule")
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+Library.swift").contains("name: \"Tags\""))
            t.expect(ServerCompatibility.requiredLevel >= 19)
        }
        t.test("every title page shows its tags, each a link to its page") {
            t.expect(source("Sources/Lumiere/Detail/DetailView.swift").contains("DetailTags(model: model)"))
            t.expect(source("Sources/Lumiere/Detail/DetailTags.swift").contains("NavigationLink(value: TagRoute(name: tag))"))
            t.expect(source("Sources/Lumiere/Shell/ShellView.swift").contains("navigationDestination(for: TagRoute.self)"))
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+Fields.swift").contains("\"Tags\""))
        }
    }
}
