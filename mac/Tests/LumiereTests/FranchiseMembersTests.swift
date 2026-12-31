import Foundation
import TestKit
import LumiereKit
import GRDB

/// A show's franchise, from the server's answer to what the page draws. The server here answers
/// both questions at once: which collections hold the show, and what is in one.
private func franchise(
    _ members: [(id: String, type: String, premiere: String)], library: @escaping @Sendable (String) -> String = { _ in "tv" },
    privateIds: Set<String> = []
) async throws -> LibraryRepository.Franchise? {
    let items = members.map {
        ["Id": $0.id, "Name": $0.id, "Type": $0.type, "PremiereDate": $0.premiere + "T00:00:00.0000000Z", "ParentId": "folder"]
    }
    let body = try JSONSerialization.data(withJSONObject: ["Ids": ["box"], "Items": items, "TotalRecordCount": items.count])
    let server = RefusingServer(status: "200 OK", body: String(decoding: body, as: UTF8.self))
    let database = try LibraryDatabase(inMemory: true)
    let session = JellyfinSession(serverURL: server.url, serverName: "T", serverId: "s", userId: "u", userName: "u", deviceId: "d")
    let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
    // As a sync leaves them: each under its library's folder, and none under the collection.
    try await database.writer.write { db in
        for (id, type) in [("box", "BoxSet")] + members.map({ ($0.id, $0.type) }) {
            try db.execute(sql: """
                INSERT INTO item (id, serverId, type, name, sortName, searchKey, isFolder, syncedAt, libraryId, parentId)
                VALUES (?, 's', ?, ?, ?, ?, 1, ?, ?, 'folder')
                """, arguments: [id, type, id, id, id, Date(), id == "box" ? "sets" : library(id)])
        }
    }
    await repository.setPrivateLibraryIds(privateIds)
    return try await repository.franchise(for: "fight")
}

@MainActor
func registerFranchiseMembersTests(_ t: TestRunner) async {
    let shows = [("else", "Series", "2024-02-29"), ("fight", "Series", "2017-02-19"), ("film", "Movie", "2017-01-05"), ("wife", "Series", "2009-09-22")]

    await t.suite("Franchise members") { t in
        await t.test("regression: a show's page has the rest of its franchise, in the order it came out") {
            let found = try await franchise(shows)
            t.expectEqual(found?.parts.map(\.id) ?? [], ["wife", "film", "fight", "else"])
            t.expectEqual(found?.parts.filter(\.isCurrent).map(\.id) ?? [], ["fight"])
        }

        await t.test("what is in a private library is left out, and not counted") {
            let one = try await franchise(shows, library: { $0 == "film" ? "secret" : "tv" }, privateIds: ["secret"])
            t.expectEqual(one?.parts.map(\.id) ?? [], ["wife", "fight", "else"])
            let two = try await franchise(shows, library: { $0 == "film" || $0 == "else" ? "secret" : "tv" }, privateIds: ["secret"])
            t.expect(two == nil, "two titles are not a franchise")
        }

        await t.test("a collection's other things, an episode or a set, are not its parts") {
            let found = try await franchise(shows + [("loose", "Episode", "2010-01-01"), ("set", "BoxSet", "2010-01-01")])
            t.expectEqual(found?.parts.count, 4)
        }
    }
}
