import ControlCore
import Foundation
import SQLite3

private func database(_ url: URL, _ sql: String) {
    var db: OpaquePointer?
    sqlite3_open(url.path, &db)
    var problem: UnsafeMutablePointer<CChar>?
    if sqlite3_exec(db, sql, nil, nil, &problem) != SQLITE_OK { expect(false, "fixture: \(problem.map { String(cString: $0) } ?? "")") }
    sqlite3_close(db)
}

private let hour = 36_000_000_000

/// A film, two episodes of one show, a video in a private library, a title that has no library.
private func server(_ url: URL, privately: String?) {
    func row(_ id: String, _ type: String, _ library: String, _ series: String, _ position: Int, _ day: Int) -> String {
        """
        INSERT INTO item VALUES ('\(id)', '\(type)', 'Name \(id)', \(library), \(series.isEmpty ? "NULL, NULL, NULL, NULL" : "'\(series)', 'Show', 2, 5"), \(hour), NULL);
        INSERT INTO user_data VALUES ('\(id)', 0, \(position), '2026-12-\(day)T20:00:00Z');
        """
    }
    database(url, """
        CREATE TABLE item (id TEXT, type TEXT, name TEXT, library_id TEXT, series_id TEXT, series_name TEXT,
                           parent_index_number INTEGER, index_number INTEGER, runtime_ticks INTEGER, extra_type TEXT);
        CREATE TABLE user_data (item_id TEXT, played INTEGER, position_ticks INTEGER, last_played TEXT);
        CREATE TABLE meta (key TEXT, value TEXT);
        CREATE TABLE library_folder (view_id TEXT, folder_id TEXT);
        INSERT INTO library_folder VALUES ('a1', 'f1'), ('b2', 'f2');
        \(privately.map { "INSERT INTO meta VALUES ('private_libraries', '\($0)');" } ?? "")
        """
        + row("film", "Movie", "'f1'", "", hour / 4, 20)
        + row("old", "Episode", "'f1'", "show", hour / 2, 21)
        + row("new", "Episode", "'f1'", "show", hour / 2, 22)
        + row("secret", "Video", "'f2'", "", hour / 2, 25)
        + row("stray", "Movie", "NULL", "", hour / 2, 24)
        + row("credits", "Movie", "'f1'", "", hour / 100 * 95, 23))
}

func testMenuShelf() {
    print("Continue Watching in the menu")
    let dir = folder(), live = dir.appendingPathComponent("server.db"), none = dir.appendingPathComponent("none.db")
    server(live, privately: "b2")
    func ids(_ url: URL, client: URL, alsoPrivate: Set<String> = []) -> [String]? {
        MenuShelf.read(server: url, client: client, alsoPrivate: alsoPrivate, finishedAt: 0.9)?.map(\.id)
    }
    let shelf = MenuShelf.read(server: live, client: none, alsoPrivate: [], finishedAt: 0.9) ?? []
    expect(shelf.map(\.id) == ["new", "film"], "latest first, one row a show, nothing private, strayed or finished: \(shelf.map(\.id))")
    expect(shelf.first?.name == "Show" && shelf.first?.detail == "S2 E5 · Name new", "an episode is under its show's name")
    expect(shelf.last?.minutesLeft == 45 && shelf.last?.progress == 0.25, "how much is left")
    expect(ids(live, client: none, alsoPrivate: ["a1"]) == [], "a library the app holds private is private, whatever the server says")
    expect(ids(live, client: none, alsoPrivate: ["c3"]) == nil, "a private library whose folder is not known leaves no answer, not its titles")
    let mixed = dir.appendingPathComponent("two.db")
    server(mixed, privately: "b2,ffff")
    expect(ids(mixed, client: none) == nil, "the same when it is the server's own list")
    expect(ids(none, client: none) == nil, "no library to read is no answer, not an empty shelf")

    let client = dir.appendingPathComponent("client.db")
    database(client, "CREATE TABLE hiddenShelfItem (itemId TEXT); INSERT INTO hiddenShelfItem VALUES ('new'), ('film');")
    expect(ids(live, client: client) == ["old"], "what was taken off the shelves stays off here")
    let broken = dir.appendingPathComponent("broken.db")
    database(broken, "CREATE TABLE other (x TEXT);")
    expect(ids(live, client: broken) == nil, "an app database that gives no answer does not bring hidden titles back")
}

func testServerNow() {
    print("What the server is doing")
    let dir = folder(), noon = Date(timeIntervalSince1970: 1_798_459_200)
    expect(ServerFiles.now(in: dir) == nil, "a server that has not said is not an idle one")
    // The server's own shape: LumiereServer internal/background/now.go.
    write(#"{"Watching":[{"Device":"Living Room","Since":"2026-12-28T11:20:00Z"}],"Working":["Looking for new files"]}"#,
          dir.appendingPathComponent(ServerFiles.nowName))
    let now = ServerFiles.now(in: dir)
    expect(now?.whoWatches == "Living Room is watching", "one device")
    expect(now?.work(pausedUntil: nil) == "Waiting for the film to end", "its work waits for the film")
    let viewer = ServerNow.Viewer(device: "Phone", since: noon)
    expect(ServerNow(watching: [viewer, viewer, viewer], working: []).whoWatches == "3 devices are watching", "several devices")
    expect(ServerNow(watching: [], working: []).whoWatches == nil, "nobody")
    expect(ServerNow(watching: [], working: ["A", "B"]).work(pausedUntil: nil) == "A, and 1 more", "two things at once")
    expect(ServerNow(watching: [viewer], working: ["A"]).work(pausedUntil: noon, locale: Locale(identifier: "en_GB"), zone: .gmt)
           .hasPrefix("Paused until "), "a pause is said before the rest")

    try! ServerFiles.pause(until: noon.addingTimeInterval(3600), in: dir)
    expect(ServerFiles.pausedUntil(in: dir, now: noon) == noon.addingTimeInterval(3600), "a pause is kept")
    expect(read(dir.appendingPathComponent(ServerFiles.pauseName))?.contains(#""Until":"20"#) == true, "in the server's shape")
    expect(ServerFiles.pausedUntil(in: dir, now: noon.addingTimeInterval(3601)) == nil, "and ends by itself")
    try! ServerFiles.pause(until: nil, in: dir)
    try! ServerFiles.pause(until: nil, in: dir)
    expect(ServerFiles.pausedUntil(in: dir, now: noon) == nil, "going on takes it away, and twice is harmless")
    let morning = ServerFiles.tomorrowMorning(after: noon)
    expect(morning > noon && morning.timeIntervalSince(noon) <= ServerFiles.longestPause, "the next morning is within what the server allows")
}

func testClientRelaunch() {
    print("Closing the client")
    let dir = folder(), told = dir.appendingPathComponent("told"), opener = dir.appendingPathComponent("open.sh")
    write("#!/bin/sh\nkill -0 $APP_PID 2>/dev/null && echo early > '\(told.path)' || echo \"$@\" > '\(told.path)'\n", opener)
    try! FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: opener.path)
    let app = Process()
    app.executableURL = URL(fileURLWithPath: "/bin/sleep")
    app.arguments = ["0.5"]
    try! app.run()
    let relaunch = ClientRelaunch.process(waitingFor: app.processIdentifier, app: URL(fileURLWithPath: "/App With Space.app"), opener: opener.path)
    relaunch.environment = ["APP_PID": String(app.processIdentifier)]
    try! relaunch.run()
    app.waitUntilExit()
    relaunch.waitUntilExit()
    expect(read(told) == "-g /App With Space.app --args --background\n",
           "opened again once the old one is gone, behind the other apps and to the menu bar only: \(read(told) ?? "never")")

    func source(_ path: String) -> String { (try? String(contentsOfFile: "Sources/Lumiere/" + path, encoding: .utf8)) ?? "" }
    let state = source("Control/ClientState.swift"), menu = source("Control/MenuView.swift")
    let order = ["app.closeFilm()", "app.leaveRoom()", "PlayerSaves.waiting", "ClientRelaunch.process", "NSApp.terminate"]
        .map { state.range(of: $0)?.lowerBound }
    expect(!order.contains(nil) && zip(order, order.dropFirst()).allSatisfy { $0! < $1! },
           "the film ends, the room closes and the place is saved before the app goes")
    expect(!state.contains("server.stop"), "regression: closing the client never stops the server")
    expect(menu.contains("showsContinue"), "the menu is where it was")
    expect(menu.contains("!app.isShowingPrivateLibraries {\n                MenuShelfRows("), "no titles on the menu while the room is open")
}
