import Foundation
import GRDB
import TestKit
import LumiereKit

/// Times every query a home rebuild makes against a copy of a real cache.
/// Skipped unless LUMIERE_HOME_PROFILE names a library.db copy — a measuring
/// tool kept beside the suite, not a test of behaviour.
@MainActor
func registerHomeProfileTests(_ t: TestRunner) async {
    guard let path = ProcessInfo.processInfo.environment["LUMIERE_HOME_PROFILE"] else { return }
    await t.suite("Home profile") { t in
        await t.test("each home query, cold then warm") {
            guard let database = try? LibraryDatabase(url: URL(fileURLWithPath: path)) else {
                t.expect(false, "cannot open \(path)"); return
            }
            let serverId = (try? await database.writer.read { db in
                try String.fetchOne(db, sql: "SELECT serverId FROM item GROUP BY serverId ORDER BY count(*) DESC LIMIT 1")
            })
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x",
                                          serverId: serverId ?? "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let libraries = (try? await repository.libraries()) ?? []
            @MainActor func time(_ name: String, _ body: @MainActor () async -> Void) async {
                var runs: [Double] = []
                for _ in 0..<3 {
                    let start = Date()
                    await body()
                    runs.append(Date().timeIntervalSince(start))
                }
                print(String(format: "    %-34@ %6.3f  %6.3f  %6.3f", name as NSString, runs[0], runs[1], runs[2]))
            }
            print("    query                                cold    warm    warm  (\(libraries.count) libraries)")
            await time("hiddenShelfIds") { _ = try? await repository.hiddenShelfIds() }
            await time("resumeEntries(100)") { _ = try? await repository.resumeEntries(limit: 100) }
            await time("nearlyFinishedSeries") { _ = try? await repository.nearlyFinishedSeries() }
            await time("forgottenEntries") { _ = try? await repository.forgottenEntries() }
            await time("watchedRecently(120)") { _ = try? await repository.watchedRecently(limit: 120) }
            await time("seriesNextUp") { _ = await repository.seriesNextUp() }
            await time("genreTallies (top level)") { _ = try? await repository.genreTallies(types: LibraryRepository.topLevelTypes) }
            await time("latest, every library") {
                for library in libraries {
                    _ = try? await repository.entries(types: [.movie, .series, .video], sort: .latestContent,
                                                      descending: true, libraryId: library.id, limit: 24)
                }
            }
            await time("recently added, all") {
                _ = try? await repository.entries(types: [.movie, .series, .video], sort: .latestContent,
                                                  descending: true, limit: 24)
            }
            await time("library card counts") {
                for library in libraries {
                    _ = try? await repository.count(types: LibraryRepository.topLevelTypes, libraryId: library.id)
                }
            }
            await time("top-10 pool") {
                _ = try? await repository.entries(types: [.movie], sort: .rating, descending: true,
                                                  libraryIds: libraries.map(\.id), limit: 60, projection: .tile)
            }
            // Everything above at once, as the pool's four readers allow.
            await time("ALL, one after another") {
                _ = try? await repository.resumeEntries(limit: 100); _ = try? await repository.nearlyFinishedSeries()
                _ = try? await repository.forgottenEntries(); _ = try? await repository.watchedRecently(limit: 120)
                _ = try? await repository.genreTallies()
                for library in libraries {
                    _ = try? await repository.entries(types: [.movie, .series, .video], sort: .latestContent,
                                                      descending: true, libraryId: library.id, limit: 24)
                    _ = try? await repository.count(types: LibraryRepository.topLevelTypes, libraryId: library.id)
                }
            }
            await time("ALL, side by side") {
                await withTaskGroup(of: Void.self) { group in
                    group.addTask { _ = try? await repository.resumeEntries(limit: 100) }
                    group.addTask { _ = try? await repository.nearlyFinishedSeries() }
                    group.addTask { _ = try? await repository.forgottenEntries() }
                    group.addTask { _ = try? await repository.watchedRecently(limit: 120) }
                    group.addTask { _ = try? await repository.genreTallies() }
                    for library in libraries {
                        let id = library.id
                        group.addTask {
                            _ = try? await repository.entries(types: [.movie, .series, .video], sort: .latestContent,
                                                              descending: true, libraryId: id, limit: 24)
                            _ = try? await repository.count(types: LibraryRepository.topLevelTypes, libraryId: id)
                        }
                    }
                }
            }
            for library in libraries.prefix(12) {
                await time("spotlight \(library.name.prefix(20))") {
                    _ = try? await repository.spotlightCandidates(libraryId: library.id)
                }
            }
        }
    }
}
