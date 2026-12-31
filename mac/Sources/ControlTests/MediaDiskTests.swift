import ControlCore
import Foundation

func testMediaDisk() {
    print("The media disk in the menu")
    expect(MediaDisk.state(power: 4) == .awake && MediaDisk.state(power: 3) == .awake, "active and idle are awake")
    expect(MediaDisk.state(power: 2) == .asleep && MediaDisk.state(power: 1) == .asleep, "stopped platters are asleep")
    expect(MediaDisk.state(power: nil) == .connected, "a disk that says nothing of its power is only connected")
    expect(MediaDisk.volumes(of: ["/Volumes/Films/A", "/Volumes/Films/B", "/Volumes/Music", "/Users/me/Films", "%AppDataPath%/x"])
           == ["Films", "Music"], "each external volume once, and none for a folder on this Mac")
    expect(MediaDisk.look(at: ["no disk of this name"]) == [MediaDisk(name: "no disk of this name", state: .missing)],
           "a disk that is not there is not connected, and has no count")

    let nub = ["USB Product Name": "Expansion"], device = ["USB Product Name": "Expansion", "USB Vendor Name": "Maker"]
    expect(MediaDisk.USBName { nub[$0] } == nil && MediaDisk.USBName { device[$0] }?.maker == "Maker",
           "a name without its maker is passed over for the whole one")

    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "UTC")!
    let british = Locale(identifier: "en_GB")
    let hour: TimeInterval = 3600, day = 24 * hour
    let start = Date(timeIntervalSince1970: 1_798_009_200)  // 23 December 2026, 07:00
    let first = start.addingTimeInterval(5 * day)
    func said(_ log: DropLog, _ now: Date) -> [String] { log.lines(now: now, calendar: calendar, locale: british) }

    var log = DropLog(count: 19, macStarted: start, isAsleep: false, now: first)
    expect(said(log, first) == ["No dropped connection since 28 December", "19 drops in the 5 days before"],
           "the drops before the first look are told as that")
    expect(log.see(count: 19, macStarted: start.addingTimeInterval(1), isAsleep: false, at: first.addingTimeInterval(60)) == 0,
           "the same count is nothing new, and the Mac's clock may move a little")
    let drop = first.addingTimeInterval(120)
    expect(log.see(count: 20, macStarted: start, isAsleep: false, at: drop) == 1, "one more is one drop")
    expect(said(log, drop.addingTimeInterval(hour))
           == ["Connection last dropped today at 07:02", "1 drop since 28 December, 19 drops in the 5 days before"],
           "a drop is told with its time")
    expect(said(log, drop.addingTimeInterval(day)).first == "Connection last dropped yesterday at 07:02", "and its day")

    // regression: all twenty drops of 27 December came while macOS had the disk asleep, and were
    // put down to the cable (2026-12-28).
    log.see(count: 20, macStarted: start, isAsleep: true, at: drop.addingTimeInterval(60))
    log.see(count: 21, macStarted: start, isAsleep: false, at: drop.addingTimeInterval(120))
    expect(said(log, drop.addingTimeInterval(hour)).first == "Connection last dropped today at 07:04, while the disk was asleep",
           "a drop is told apart from one while the disk was working")
    log.see(count: 21, macStarted: start, isAsleep: true, at: drop.addingTimeInterval(180))
    log.see(count: 22, macStarted: start, isAsleep: false, at: drop.addingTimeInterval(2 * hour))
    expect(!log.lastWasAsleep, "nobody knows how it was two hours after the last look")

    // One drop a day for six days, then a change.
    var weeks = DropLog(count: 0, macStarted: start, isAsleep: false, now: start)
    expect(said(weeks, start.addingTimeInterval(day)) == ["No dropped connection since 23 December"], "none at all")
    for n in 1...6 {
        let at = start.addingTimeInterval(Double(n) * day)
        weeks.see(count: n - 1, macStarted: start, isAsleep: false, at: at.addingTimeInterval(-60))
        weeks.see(count: n, macStarted: start, isAsleep: false, at: at)
    }
    expect(said(weeks, start.addingTimeInterval(9.5 * day)).last == "4 drops in the last 7 days",
           "nothing is claimed about days without a record")
    expect(said(weeks, start.addingTimeInterval(14.5 * day))
           == ["Connection last dropped on 29 December at 07:00", "No drops in the last 7 days, 6 in the 7 before"],
           "two weeks side by side tell whether the change helped")
    expect(said(weeks, start.addingTimeInterval(40 * day)) == ["Connection last dropped on 29 December at 07:00"],
           "after that, only how long it has held")
    weeks.see(count: 7, macStarted: start, isAsleep: false, at: start.addingTimeInterval(90 * day))
    expect(weeks.drops.count == 1, "old ones are not kept for ever")

    // After a restart macOS counts from nought.
    var again = DropLog(count: 4, macStarted: start, isAsleep: false, now: first)
    let restarted = first.addingTimeInterval(2 * day)
    expect(again.see(count: 5, macStarted: restarted, isAsleep: false, at: restarted.addingTimeInterval(60)) == 5,
           "a restart starts the count again, though it is higher")
    expect(said(again, restarted.addingTimeInterval(hour)).first == "No dropped connection since 30 December",
           "drops nobody was there to see have no time")

    // regression: macOS had two records of the disk, 8 and 10, and one or the other was read. A
    // hundred drops were told in a night when there were none (2026-12-29).
    let records: [String: [String: Any]] = [
        "a": ["USBProductString": "Expansion", "USBVendorString": "Maker", "Reattached": 10],
        "b": ["USBProductString": "Expansion", "USBVendorString": "Maker", "Reattached": 8],
        "c": ["USBProductString": "Expansion", "USBVendorString": "Another", "Reattached": 5]]
    let usb = MediaDisk.USBName { device[$0] }
    expect(usb.flatMap { MediaDisk.drops(of: $0, in: records) } == 18, "every record of the disk counts, and no other disk's")
    expect(usb.flatMap { MediaDisk.drops(of: $0, in: [:]) } == nil, "no record is not nought")
    var steady = DropLog(count: 10, macStarted: start, isAsleep: false, now: first)
    expect([8, 10, 8, 10, 11].map { steady.see(count: $0, macStarted: start, isAsleep: false, at: first.addingTimeInterval(60)) }
           == [0, 0, 0, 0, 1], "a count that fell and rose again is no drop")

    // The menu never waits on the disk, and the time of a drop is known to the minute.
    func source(_ path: String) -> String { (try? String(contentsOfFile: "Sources/" + path, encoding: .utf8)) ?? "" }
    expect(source("Lumiere/Control/ServerStartup.swift").contains("if beat % 12 == 0 { await monitor.disks.look() }"),
           "looked at every minute, window or not")
    expect(source("Lumiere/Control/DiskWatch.swift").contains("Task.detached(priority: .utility)"), "off the main thread")
    // `logs` written at every look would draw the menu again every minute, open or not.
    expect(source("Lumiere/Control/DiskWatch.swift").contains("guard isNews else { return }\n        logs = latest"),
           "the menu is drawn again for news only")
    let reader = source("ControlCore/MediaDisk.swift")
    expect(!reader.contains("FileManager") && !reader.contains("MNT_WAIT") && !reader.contains("open("),
           "the disk itself is never asked")
}
