import Foundation
import GRDB
import TestKit
import LumiereKit

/// Times a full read of every library, twice, against a copy of a real server
/// and a copy of a real cache, and says what each pass wrote. Skipped unless
/// LUMIERE_SYNC_PROFILE names the cache's copy, with LUMIERE_SYNC_SERVER and
/// LUMIERE_SYNC_TOKEN for the server's: a measuring tool kept beside the suite.
@MainActor
func registerSyncProfileTests(_ t: TestRunner) async {
    let env = ProcessInfo.processInfo.environment
    guard let path = env["LUMIERE_SYNC_PROFILE"], let token = env["LUMIERE_SYNC_TOKEN"],
          let server = env["LUMIERE_SYNC_SERVER"].flatMap(URL.init(string:)) else { return }
    await t.suite("Sync profile") { t in
        await t.test("a full read of every library, twice") {
            let database = try LibraryDatabase(url: URL(fileURLWithPath: path))
            let (serverId, user) = try await database.writer.read { db in
                (try String.fetchOne(db, sql: "SELECT serverId FROM library WHERE serverId <> 'local' LIMIT 1") ?? "s",
                 env["LUMIERE_SYNC_USER"] ?? "u")
            }
            let session = JellyfinSession(serverURL: server, serverName: "copy", serverId: serverId,
                                          userId: user, userName: "u", deviceId: "sync-profile")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: token))
            // LUMIERE_SYNC_ONLY="Movies,TV Shows": a full read of everything takes minutes.
            let only = (env["LUMIERE_SYNC_ONLY"] ?? "").split(separator: ",").map(String.init)
            let libraries = try await repository.libraries().filter {
                $0.holdsPlayableVideo && $0.serverId == serverId && (only.isEmpty || only.contains($0.name))
            }
            for pass in 1...2 {
                let start = Date()
                var seen = 0, wrote = 0
                let before = try await database.writer.write { $0.totalChangesCount }
                for library in libraries {
                    let report = try await repository.syncLibrary(id: library.id, mode: .full)
                    seen += report.seen
                    if report.wroteSomething { wrote += 1 }
                }
                let rows = try await database.writer.write { $0.totalChangesCount } - before
                print(String(format: "    pass %d: %d titles in %.1f s, %d rows written, %d of %d libraries had news",
                             pass, seen, Date().timeIntervalSince(start), rows, wrote, libraries.count))
            }
            for pass in 1...2 {
                let start = Date()
                let isNew = try await repository.refreshFacts()
                print(String(format: "    facts, ask %d: %@ in %.2f s", pass, isNew ? "saved" : "unchanged", Date().timeIntervalSince(start)))
            }
        }
    }
}
