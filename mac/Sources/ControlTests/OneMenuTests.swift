import ControlCore
import Foundation

/// The menu and Settings as a person meets them: each thing once, all of it reachable, and the
/// right version. All three were wrong on 30 December 2026.
func testOneMenu() {
    print("One menu, one Settings")
    let root = URL(fileURLWithPath: "Sources/Lumiere", isDirectory: true)
    let files = (FileManager.default.enumerator(at: root, includingPropertiesForKeys: nil)?.compactMap { $0 as? URL } ?? [])
        .filter { $0.pathExtension == "swift" }
    var text: [String: String] = [:]
    for file in files { text[file.lastPathComponent] = read(file) }
    func all(_ pattern: String, in names: [String]) -> [String] {
        let regex = try! NSRegularExpression(pattern: pattern)
        return names.flatMap { name -> [String] in
            let source = text[name] ?? ""
            expect(!source.isEmpty, "\(name) is there to be read")
            return regex.matches(in: source, range: NSRange(source.startIndex..., in: source))
                .compactMap { Range($0.range(at: 1), in: source).map { String(source[$0]) } }
        }
    }
    let menu = ["MenuView.swift", "MenuHeader.swift", "MissingLibraryRows.swift"]
    let offered = all(#"(?:MenuCommand|MenuRow)\([^"]*(?:symbol: "[^"]*"[^"]*)?title: "([^"]+)""#, in: menu)
    expect(offered.count >= 6 && Set(offered).count == offered.count, "regression: the menu offers each thing once: \(offered)")

    // Settings has the rest. The log is in both: a server that will not start has no Settings to open.
    let page = all(#"(?:Button|Toggle|LabeledContent)\("([^"]+)""#, in: ["MacServerPage.swift"])
    expect(page.count >= 6 && Set(page).isDisjoint(with: offered), "regression: nothing in the menu is in Settings again")
    let windows = text["LumiereApp.swift"]?.components(separatedBy: "Window(\"").dropFirst().map { $0.prefix { $0 != "\"" } } ?? []
    expect(windows == ["Lumiere", "Backups"], "regression: Lumiere has one Settings, not a window of the server's own beside it: \(windows)")
    expect(text["SettingsStore.swift"]?.contains("case DockPresence.key:") == true, "the Dock icon follows its switch in Settings")

    for (name, source) in text.sorted(by: { $0.key < $1.key }) {
        // regression: Server Settings was 640 points high and would not scroll to the rest.
        if source.contains("scrollDisabled(true)") { expect(false, "regression: \(name) holds a page that cannot be scrolled") }
        // regression: it said "Lumiere Server 10.11.11", which is the Jellyfin it speaks like.
        if source.contains("[\"Version\"]") { expect(false, "regression: \(name) shows the server's Jellyfin number") }
    }
    // The card after an update tells of the version it came with.
    let plist = NSDictionary(contentsOf: URL(fileURLWithPath: "Resources/Info.plist", isDirectory: false))
    let version = plist?["CFBundleShortVersionString"] as? String ?? "none"
    let told = all(#"static let version = "([^"]+)""#, in: ["WhatsNew.swift"]).first ?? "nothing"
    expect(version.hasPrefix(told + "."), "What's New tells of \(told), and Lumiere is \(version)")

    let bundle = read(URL(fileURLWithPath: "Scripts/bundle.sh", isDirectory: false)) ?? ""
    expect(bundle.contains("Add :LumiereBuilt string") && bundle.contains("Add :LumiereServerBuild string"),
           "the version shown carries the day of the build, written by the build")

    let body = text["MenuView.swift"] ?? ""
    expect(body.contains("if showsContinue, isServing,") && body.contains("if showsSharing, isServing {"),
           "a server that is off offers nothing to play and no address")

    // Whatever stops the server asks first while someone watches, and tells the menu why not.
    var stops = 0
    for name in ["MenuView.swift", "MenuHeader.swift", "MacServerPage.swift"] {
        let lines = (text[name] ?? "").components(separatedBy: "\n")
        for (n, line) in lines.enumerated() where line.contains("server.stop()") || line.contains("server.restart()") {
            stops += 1
            expect(lines[max(0, n - 4)...n].joined().contains("mayStopServer("), "regression: \(name):\(n + 1) asks before it ends someone's film")
        }
    }
    expect(stops == 2, "the switch and the restart (\(stops))")
}
