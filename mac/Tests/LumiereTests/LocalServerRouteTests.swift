import Foundation
import TestKit
import LumiereKit

/// Reaching a server that runs on this Mac.
@MainActor
func registerLocalServerRouteTests(_ t: TestRunner) {
    let saved = URL(string: "http://192.168.50.15:8098")!
    let id = "58d5d5c72073eb69d0b53b346ee510ad"

    t.suite("Server on this Mac") { t in
        t.test("regression: this Mac's server is reached at 127.0.0.1, not its home-network address") {
            // Away from home the saved address belonged to nobody: requests waited to
            // time out, and one launch took 24 minutes to say it was offline.
            let routed = LocalServerRoute.url(saved: saved, savedServerId: id, localServerId: id)
            t.expectEqual(routed.absoluteString, "http://127.0.0.1:8098")
        }
        t.test("a server on another machine keeps its address") {
            t.expectEqual(LocalServerRoute.url(saved: saved, savedServerId: id, localServerId: "another"), saved)
            t.expectEqual(LocalServerRoute.url(saved: saved, savedServerId: id, localServerId: nil), saved)
        }
        t.test("ids match without case or dashes, as Jellyfin writes both") {
            let dashed = "58D5D5C7-2073-EB69-D0B5-3B346EE510AD"
            t.expectEqual(LocalServerRoute.url(saved: saved, savedServerId: id, localServerId: dashed).host, "127.0.0.1")
        }
        t.test("the session keeps everything but the address") {
            let session = JellyfinSession(serverURL: saved, serverName: "Lumiere Server", serverId: id,
                                          userId: "u", userName: "n", deviceId: "d")
            let routed = LocalServerRoute.routed(session, localServerId: id)
            t.expectEqual(routed.serverURL.host, "127.0.0.1")
            t.expectEqual(routed.serverId, id)
            t.expectEqual(routed.userId, "u")
            t.expectEqual(LocalServerRoute.routed(session, localServerId: nil), session)
        }
        t.test("the server's record is read for its id; a missing or broken one is no answer") {
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-witness-\(UUID().uuidString)")
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            defer { try? FileManager.default.removeItem(at: dir) }
            let file = dir.appendingPathComponent("witness.json")
            try? Data(#"{"serverId":"\#(id)","items":44000,"seen":"2026-11-15T00:00:00Z"}"#.utf8).write(to: file)
            t.expectEqual(LocalServerRoute.witnessedServerId(at: file), id)
            try? Data("not json".utf8).write(to: file)
            t.expectNil(LocalServerRoute.witnessedServerId(at: file))
            t.expectNil(LocalServerRoute.witnessedServerId(at: dir.appendingPathComponent("missing.json")))
        }
    }
}
