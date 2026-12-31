import Synchronization
import ControlCore
import Foundation

// LumiereControl's tests. An executable rather than XCTest: this machine has
// Command Line Tools and no Xcode. `swift run ControlTests`; exits non-zero
// on any failure.

var failures = 0
func expect(_ ok: Bool, _ what: String) {
    print(ok ? "  ✓ \(what)" : "  ✗ \(what)")
    if !ok { failures += 1 }
}

func folder() -> URL {
    let url = FileManager.default.temporaryDirectory
        .appendingPathComponent("control-tests-\(UUID().uuidString)")
    try! FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    return url
}

func write(_ text: String, _ url: URL) { try! text.write(to: url, atomically: true, encoding: .utf8) }
func read(_ url: URL) -> String? { try? String(contentsOf: url, encoding: .utf8) }

print("Backup swap")
do {
    let dir = folder()
    let live = dir.appendingPathComponent("library.db")
    write("today", live)
    write("today-wal", dir.appendingPathComponent("library.db-wal"))
    write("today-shm", dir.appendingPathComponent("library.db-shm"))
    let backup = dir.appendingPathComponent("library-20260920.db")
    write("sunday", backup)

    try BackupSwap.swap(in: backup, dataDir: dir)

    expect(read(live) == "sunday", "the backup is now the live database")
    expect(read(backup) == "sunday", "the backup itself is untouched")
    let names = try FileManager.default.contentsOfDirectory(atPath: dir.path)
    let aside = names.filter { $0.hasPrefix("library.db.before-restore-") }
    expect(aside.count == 3, "today's database, WAL and SHM are set aside, not deleted")
    expect(aside.contains { !$0.hasSuffix("-wal") && !$0.hasSuffix("-shm")
                            && read(dir.appendingPathComponent($0)) == "today" },
           "the set-aside database holds today's data")
    expect(!names.contains("library.db-wal"), "no stale WAL is left to replay into the copy")
}

do {
    let dir = folder()
    let backup = dir.appendingPathComponent("library-1.db")
    write("only", backup)
    try BackupSwap.swap(in: backup, dataDir: dir)
    expect(read(dir.appendingPathComponent("library.db")) == "only", "restores with no live database at all")
}

do {
    let dir = folder()
    write("today", dir.appendingPathComponent("library.db"))
    let missing = dir.appendingPathComponent("gone.db")
    var threw = false
    do { try BackupSwap.swap(in: missing, dataDir: dir) } catch { threw = true }
    expect(threw, "a missing backup is an error")
    let names = (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
    expect(names.contains("library.db") && read(dir.appendingPathComponent("library.db")) == "today",
           "a failed restore leaves today's database exactly where it was")
}

try restoresThatFail()

print("Old copies")
do {
    for (name, want) in [
        ("library.db.pre-onefile.20260922-194836", true),
        ("library.db.pre-scanner", true),
        ("library.db.before-restore-20260923T101500Z", true),
        ("library.db.before-restore-20260923T101500Z-wal", true),
        ("library.db", false), ("library.db-wal", false), ("library.db-shm", false),
        ("backups", false), ("tmdb.token", false), ("library.dbx.pre-x", false),
    ] {
        expect(OldCopies.isOldCopy(name) == want, "\(name) is \(want ? "" : "not ")an old copy")
    }
    let dir = folder()
    write("live", dir.appendingPathComponent("library.db"))
    write("old", dir.appendingPathComponent("library.db.pre-test"))
    let listed = OldCopies.list(in: dir)
    expect(listed.count == 1 && listed[0].bytes == 3, "lists the old copy with its size, not the live one")
}

print("Library stats")
do {
    let dir = folder()
    let db = dir.appendingPathComponent("library.db")
    // Built with the sqlite3 tool: the same engine the server writes with, and
    // no test-only code path in ControlCore for making a database.
    let now = Date()
    let iso = ISO8601DateFormatter()
    iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    let old = iso.string(from: now.addingTimeInterval(-3600))
    let sql = """
    CREATE TABLE item (id TEXT PRIMARY KEY, type TEXT, library_id TEXT, extra_type TEXT);
    CREATE TABLE user_data (item_id TEXT, played INTEGER, position_ticks INTEGER, source TEXT, updated_at TEXT);
    CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT);
    CREATE TABLE library_folder (view_id TEXT, folder_id TEXT);
    INSERT INTO library_folder VALUES ('aa11', 'f00d01'), ('bb22', 'f00d02');
    INSERT INTO meta VALUES ('private_libraries', 'bb22'), ('auto_scan_at', '2026-10-13T17:15:28Z'),
        ('server_settings', '{"ListensOnNetwork": true, "ScanEveryHours": 6}');
    INSERT INTO item VALUES ('m1','Movie','f00d01',NULL), ('m2','Movie','f00d01',NULL),
        ('x1','Movie','f00d01','Trailer'), ('s1','Series','f00d01',NULL),
        ('e1','Episode','f00d01',NULL), ('e2','Episode','f00d01',NULL),
        ('p1','Movie','f00d02',NULL), ('p2','Episode','f00d02',NULL),
        ('a1','Audio','f00d01',NULL);
    INSERT INTO user_data VALUES ('m1',1,0,'jellyfin','\(old)'), ('e1',0,500,'jellyfin','\(old)'),
        ('p1',1,0,'jellyfin','\(old)'), ('p2',0,900,'jellyfin','\(old)');
    """
    let make = Process()
    make.executableURL = URL(fileURLWithPath: "/usr/bin/sqlite3")
    make.arguments = [db.path, sql]
    try make.run(); make.waitUntilExit()

    guard let s = LibraryStats.read(database: db) else {
        expect(false, "an existing database can be read"); exit(1)
    }
    expect(s.films == 2, "films are counted, extras are not (\(s.films))")
    expect(s.episodes == 2 && s.shows == 1 && s.tracks == 1, "episodes, shows and tracks")
    expect(s.watched == 1, "a watched film in a private library is not counted (\(s.watched))")
    expect(s.inProgress == 1, "nor is a half-watched episode in one (\(s.inProgress))")
    expect(s.listensOnNetwork, "home-network sharing is read from the server's own settings")

    let settings = LibraryStats.read(database: db, counts: false)
    expect(settings?.listensOnNetwork == true && settings?.films == 0, "the menu reads the settings and counts nothing")
    expect(LibraryStats.read(database: dir.appendingPathComponent("none.db")) == nil,
           "a missing database is nil, not an empty library")
}

print("Watchdog")
do {
    var dog = Watchdog()
    let t0 = Date(timeIntervalSince1970: 0)
    expect(dog.probed(answered: false, now: t0) == .none, "one missed probe is not a dead server")
    expect(dog.probed(answered: false, now: t0) == .none, "nor two")
    expect(dog.probed(answered: true, now: t0) == .none, "an answer resets the count")
    _ = dog.probed(answered: false, now: t0)
    _ = dog.probed(answered: false, now: t0)
    expect(dog.probed(answered: false, now: t0) == .restart(after: .seconds(1)),
           "three in a row restart it, almost at once")
    expect(dog.crashed(now: t0) == .restart(after: .seconds(2)), "a crash restarts it, a little later")
    _ = dog.crashed(now: t0)
    _ = dog.crashed(now: t0)
    expect(dog.crashed(now: t0) == .restart(after: .seconds(16)), "the pause keeps growing")
    expect(dog.crashed(now: t0) == .giveUp, "a sixth restart in ten minutes gives up")
    expect(dog.crashed(now: t0.addingTimeInterval(601)) == .restart(after: .seconds(1)),
           "after a quiet ten minutes it tries again")
}

print("Restore into an emptied data folder")
do {
    let dir = folder()
    let backup = dir.appendingPathComponent("library-20261024.db")
    write("yesterday", backup)
    let gone = dir.appendingPathComponent("LumiereServer")   // the cleaner took the folder too
    try BackupSwap.swap(in: backup, dataDir: gone)
    expect(read(gone.appendingPathComponent("library.db")) == "yesterday",
           "the folder is made again and the backup goes in")
}

print("Backup health")
do {
    let now = Date(timeIntervalSince1970: 1_000_000)
    let hours = { (h: Double) in now.addingTimeInterval(-h * 3600) }
    let fresh = BackupHealth.summarize(newest: hours(3), mirror: ("Media", hours(3), true), now: now)
    expect(!fresh.warning && fresh.text.contains("second copy on Media"), "both places fresh: \(fresh.text)")
    expect(BackupHealth.summarize(newest: hours(50), mirror: nil, now: now).warning,
           "a newest copy over 48 hours old is a warning")
    expect(BackupHealth.summarize(newest: nil, mirror: nil, now: now).text.hasPrefix("No backup yet"),
           "no copy at all says so")
    expect(fresh.brief == "3 hours ago" && BackupHealth.summarize(newest: nil, mirror: nil, now: now).brief == "None yet",
           "in two or three words for the menu, where the whole line was cut off")
    expect(BackupHealth.summarize(newest: hours(3), mirror: ("Drive", nil, true), now: now).brief == "Second copy late",
           "and what is late is what it says")
    let away = BackupHealth.summarize(newest: hours(3), mirror: ("Drive", hours(20), false), now: now)
    expect(!away.warning && away.text.contains("second copy on Drive"), "a disk away overnight is fine")
    let long = BackupHealth.summarize(newest: hours(3), mirror: ("Drive", hours(72), false), now: now)
    expect(long.warning && long.text.contains("Drive not attached"), "away for three days is a warning")
    expect(BackupHealth.summarize(newest: hours(3), mirror: ("Drive", nil, true), now: now).warning,
           "a second folder that never got a copy is a warning")
}

backupListingTests()

print("launchd job")
do {
    let running = """
    gui/501/com.lumiere.server = {
    	active count = 1
    	state = running
    	program = /Applications/Lumiere.app/Contents/Resources/lumiered
    	pid = 4242
    	last exit code = 0
    	endpoints = {
    		state = waiting
    	}
    }
    """
    expect(LaunchdJob.parse(running) == LaunchdJob(running: true, pid: 4242, lastExit: 0,
                                                   program: "/Applications/Lumiere.app/Contents/Resources/lumiered"),
           "a running job: state, pid, last exit and the server it runs")
    let crashed = "x = {\n\tstate = not running\n\tlast exit code = 2\n}\n"
    expect(LaunchdJob.parse(crashed) == LaunchdJob(running: false, lastExit: 2), "a job that exited 2")
    let never = "x = {\n\tstate = not running\n\tlast exit code = (never exited)\n}\n"
    expect(LaunchdJob.parse(never) == LaunchdJob(running: false), "never exited is nil, not zero")
    expect(LaunchdJob.parse("Could not find service") == LaunchdJob(running: false),
           "no job reads as not running")
    // regression: the server stayed down after an install. launchd's own words.
    let stale = "x = {\n\tstate = spawn scheduled\n\tlast exit code = 78: EX_CONFIG\n\tjob state = spawn failed\n}\n"
    let parsed = LaunchdJob.parse(stale)
    expect(parsed.lastExit == 78, "an exit code followed by its name is still read: \(String(describing: parsed.lastExit))")
    expect(parsed.needsReregistering, "regression: a job launchd cannot spawn is registered again, not kickstarted")
    expect(!LaunchdJob(running: true, lastExit: 78).needsReregistering, "a running job is left alone")
    expect(!LaunchdJob(running: false, lastExit: 0).needsReregistering, "a clean stop is not a broken job")
}
print("Re-registering waits for bootout")
do {
    // regression: the server stayed down after the 2026-11-11 install. Control
    // re-registered while launchd was still removing the stale job, and the new
    // registration inherited it. Registering must wait until the job is gone.
    let remaining = Mutex(3)
    let pauses = Mutex(0)
    let gone = await waitUntilGone(exists: { remaining.withLock { $0 -= 1; return $0 >= 0 } },
                                   pause: { pauses.withLock { $0 += 1 } })
    expect(gone, "regression: waits through a job launchd is still removing")
    let paused = pauses.withLock { $0 }
    expect(paused == 3, "paused until launchd reported it gone, not once: \(paused)")
    let never = await waitUntilGone(attempts: 4, exists: { true }, pause: {})
    expect(!never, "a job that never leaves is reported, so the caller still registers")
}
print("A stale job is retried during a watched start")
do {
    // regression: the server stayed down after the 2026-11-11 installs. One
    // registration made before macOS had the new signature, then ninety seconds
    // of waiting with nothing looking at launchd.
    let stale = LaunchdJob(running: false, lastExit: 78, spawnFailed: true)
    expect(StaleJobRetry.shouldReregister(tick: 20, attempts: 0, job: stale),
           "regression: still stale five seconds into the watch, registered again")
    expect(StaleJobRetry.shouldReregister(tick: 100, attempts: 5, job: stale), "and again, a few times")
    expect(!StaleJobRetry.shouldReregister(tick: 120, attempts: 6, job: stale), "but not forever")
    expect(!StaleJobRetry.shouldReregister(tick: 21, attempts: 0, job: stale), "only on the five-second beat")
    expect(!StaleJobRetry.shouldReregister(tick: 0, attempts: 0, job: stale), "not at once: the start just registered it")
    expect(!StaleJobRetry.shouldReregister(tick: 20, attempts: 0, job: LaunchdJob(running: true, pid: 1)),
           "a job that came up is left alone")
    expect(!StaleJobRetry.shouldReregister(tick: 20, attempts: 0, job: nil), "no job: the start's own path handles it")
}
print("Install script")
do {
    // regression: the server stayed down after installs. The job leaves launchd
    // before the app is replaced, so nothing spawns a half-copied binary, and the
    // new app loads it again — the install never kickstarts it.
    let script = (try? String(contentsOfFile: "Scripts/install.sh", encoding: .utf8)) ?? ""
    expect(script.contains("com.lumiere.lumiered"), "the install stops the server by the agent's own label")
    let bootout = script.range(of: "launchctl bootout")
    let replace = script.range(of: "rm -rf \"$DEST\"")
    expect(bootout != nil && replace != nil && bootout!.lowerBound < replace!.lowerBound,
           "regression: the install boots the server's job out of launchd before replacing the app")
    expect(!script.contains("launchctl kickstart"), "regression: no kickstart of a job left on the old signature")
}
testServerLaunchAgent()
testMenuShelf()
testServerNow()
testClientRelaunch()
testOneMenu()
testMenuBarPresence()
testMediaDisk()

print("Files shared with the server")
do {
    let dir = folder()
    try ServerFiles.writeSettings(backupMirror: "/Volumes/M/Backups", cache: "", in: dir)
    let settings = read(dir.appendingPathComponent("com.lumiere.server.json"))
    expect(settings == #"{"backupMirror":"/Volumes/M/Backups"}"#, "settings written, empty left out: \(settings ?? "")")
    try ServerFiles.requestFreshStart(in: dir)
    expect(FileManager.default.fileExists(atPath: dir.appendingPathComponent("com.lumiere.server.start-fresh").path),
           "Start Fresh leaves its marker")
    expect(ServerFiles.refusal(in: dir) == nil, "no refusal file, no refusal")
    write(#"{"reason":"the library database is missing","at":"2026-11-09T20:00:00Z"}"#,
          dir.appendingPathComponent("com.lumiere.server.refused.json"))
    expect(ServerFiles.refusal(in: dir) == "the library database is missing", "the refusal's reason is read")
}

print(failures == 0 ? "All passed" : "\(failures) failed")
exit(failures == 0 ? 0 : 1)
