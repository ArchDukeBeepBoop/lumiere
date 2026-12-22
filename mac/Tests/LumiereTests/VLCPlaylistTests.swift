import Foundation
import TestKit
import LumiereKit

@MainActor
func registerVLCPlaylistTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let folder = URL(fileURLWithPath: "/Users/me/Lists")
    func parse(_ text: String, _ name: String) -> VLCPlaylist.Parsed {
        VLCPlaylist.parse(Data(text.utf8), fileURL: folder.appendingPathComponent(name))
    }
    t.suite("VLC playlists") { t in
        t.test("an .xspf as VLC writes it: its title, each track's file, streams left out") {
            let xspf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <playlist xmlns="http://xspf.org/ns/0/" xmlns:vlc="http://www.videolan.org/vlc/playlist/ns/0/" version="1">
              <title>Late Night</title>
              <trackList>
                <track><location>file:///Volumes/Media/Films/Caf%C3%A9%20Society.mkv</location><title>Track</title><duration>5400000</duration>
                  <extension application="http://www.videolan.org/vlc/playlist/0"><vlc:id>0</vlc:id></extension></track>
                <track><location>https://example.com/live.m3u8</location></track>
                <track><location>file:///Volumes/Media/Two.mp4</location></track>
              </trackList>
              <extension application="http://www.videolan.org/vlc/playlist/0"><vlc:item tid="0"/></extension>
            </playlist>
            """
            let parsed = parse(xspf, "late.xspf")
            t.expectEqual(parsed.title, "Late Night", "the playlist's title, not a track's")
            t.expectEqual(parsed.files.map(\.path), ["/Volumes/Media/Films/Café Society.mkv", "/Volumes/Media/Two.mp4"])
        }
        t.test("an .m3u: its #PLAYLIST name, absolute paths with spaces, relative paths, file URLs") {
            let m3u = "#EXTM3U\n#PLAYLIST:Rainy Day\n#EXTINF:5400,Film\n/Volumes/Media/A Film.mkv\nsub/B.mkv\nfile:///Volumes/C.mkv\nhttp://x/stream\n"
            let parsed = parse(m3u, "rain.m3u")
            t.expectEqual(parsed.title, "Rainy Day")
            t.expectEqual(parsed.files.map(\.path), ["/Volumes/Media/A Film.mkv", "/Users/me/Lists/sub/B.mkv", "/Volumes/C.mkv"])
            t.expectEqual(parse("/a.mkv\n", "Named After File.m3u8").title, "Named After File")
        }
        t.test("a .pls: its File lines") {
            let pls = "[playlist]\nFile1=/Volumes/One.mkv\nTitle1=One\nFile2=file:///Volumes/Two.mkv\nNumberOfEntries=2\n"
            t.expectEqual(parse(pls, "x.pls").files.map(\.path), ["/Volumes/One.mkv", "/Volumes/Two.mkv"])
        }
        t.test("a name with an accent is sent both composed and decomposed") {
            let candidates = VLCPlaylist.pathCandidates(URL(fileURLWithPath: "/m/Cafe\u{301}.mkv"))
            t.expect(candidates.contains("/m/Caf\u{e9}.mkv") && candidates.contains("/m/Cafe\u{301}.mkv"))
            t.expectEqual(VLCPlaylist.pathCandidates(URL(fileURLWithPath: "/m/plain.mkv")), ["/m/plain.mkv"])
        }
        t.test("only playlist files on this Mac are offered for import") {
            t.expect(VLCPlaylist.isImportable(URL(fileURLWithPath: "/a/b.XSPF")))
            t.expect(!VLCPlaylist.isImportable(URL(string: "https://host/live.m3u8")!), "an HLS address still just plays")
            t.expect(!VLCPlaylist.isImportable(URL(fileURLWithPath: "/a/b.mkv")))
        }
        t.test("the summary counts what was left out and never names it") {
            let data = Data(#"{"Id":"p","Added":3,"NotInLibrary":2,"OtherRoom":1}"#.utf8)
            let result = try! JSONDecoder().decode(PlaylistImportResult.self, from: data)
            t.expectEqual(result.summary(name: "Mix"),
                          "Imported “Mix”: 3 titles. Skipped 2 not in your library, 1 left out because it belongs to the other room.")
            let none = try! JSONDecoder().decode(PlaylistImportResult.self, from: Data(#"{"Added":0,"NotInLibrary":4,"OtherRoom":0}"#.utf8))
            t.expect(none.summary(name: "X").hasPrefix("Nothing in “X” matched"))
        }
        t.test("import is wired: File menu, Playlists page, drop asks first, each room its own") {
            t.expect(source("Sources/Lumiere/Menu/AppCommands.swift").contains("Import VLC Playlist…"))
            t.expect(source("Sources/Lumiere/Library/ServerBrowserView+Chrome.swift").contains("app.choosePlaylistToImport()"))
            t.expect(source("Sources/Lumiere/RootView.swift").contains("VLCPlaylist.isImportable($0)"), "a dropped playlist is accepted")
            t.expect(source("Sources/Lumiere/AppModel+Open.swift").contains("PlaylistImportPrompt.shared.url = url"), "and asked about")
            t.expect(source("Sources/Lumiere/AppModel+PlaylistImport.swift").contains("room: isShowingPrivateLibraries"))
            t.expect(source("Sources/LumiereKit/Library/LibraryRepository+Playlists.swift")
                .contains("room.contains($0.id) == inRoom"), "pickers offer each room its own playlists")
            t.expect(RoomFilter.options(libraries: []).contains(.playlists), "the room has a Playlists tab")
        }
    }
}
