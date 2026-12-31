import ControlCore
import Foundation

/// The server's own launchd agent file. See `ServerLaunchAgent`.
func testServerLaunchAgent() {
    print("The server's launch agent")
    let binary = URL(fileURLWithPath: "/Applications/Lumiere.app/Contents/Resources/lumiered")
    let data = ServerLaunchAgent.plist(binary: binary)
    let agent = (try? PropertyListSerialization.propertyList(from: data, format: nil)) as? [String: Any] ?? [:]

    // regression: the server stayed down after the 2026-11-16 install, for good.
    // The SMAppService job was tied to one build's signature (these builds have
    // no Team ID), and once macOS rebuilt its record it had lost its link to the
    // app — "Bundle identifiers from launchd plist ignored" — beyond repair.
    expect((agent["ProgramArguments"] as? [String]) == [binary.path],
           "regression: the agent names the server by its path")
    expect(agent["BundleProgram"] == nil && agent["AssociatedBundleIdentifiers"] == nil,
           "regression: nothing ties the agent to the app's signature or bundle")
    expect(agent["Label"] as? String == "com.lumiere.lumiered", "its own label")
    expect(ServerLaunchAgent.label != ServerLaunchAgent.retiredLabel,
           "regression: never the retired job's label, which macOS may still hold")
    expect(agent["RunAtLoad"] as? Bool == true, "starts at login")
    expect((agent["KeepAlive"] as? [String: Bool])?["SuccessfulExit"] == false,
           "restarted after a crash, left stopped after Stop")
    expect(ServerLaunchAgent.plistURL(home: URL(fileURLWithPath: "/Users/someone")).path
           == "/Users/someone/Library/LaunchAgents/com.lumiere.lumiered.plist",
           "written where launchd loads a person's own agents at login")

    expect(!ServerLaunchAgent.needsWriting(existing: data, wanted: data), "an unchanged file is left alone")
    let elsewhere = URL(fileURLWithPath: "/Users/someone/Apps/Lumiere.app/Contents/Resources/lumiered")
    expect(ServerLaunchAgent.needsWriting(existing: ServerLaunchAgent.plist(binary: elsewhere), wanted: data),
           "a file naming another copy of the app is rewritten")
    expect(ServerLaunchAgent.needsWriting(existing: nil, wanted: data), "a missing file is written")
    expect(ServerLaunchAgent.needsWriting(existing: Data("not a plist".utf8), wanted: data),
           "an unreadable file is rewritten")
    if let same = try? PropertyListSerialization.propertyList(from: data, format: nil),
       let reencoded = try? PropertyListSerialization.data(fromPropertyList: same, format: .binary, options: 0) {
        expect(!ServerLaunchAgent.needsWriting(existing: reencoded, wanted: data),
               "the same file in another encoding is left alone, and launchd not reloaded for it")
    }

    let source = (try? String(contentsOfFile: "Sources/Lumiere/Control/ServerAgent.swift", encoding: .utf8)) ?? ""
    expect(!source.isEmpty, "ServerAgent.swift moved — point this test at it")
    expect(!source.replacingOccurrences(of: "unregister()", with: "").contains(".register()"),
           "regression: the server is never registered through SMAppService again")
    expect(source.contains("retireOldRegistration"),
           "regression: the old registration is retired, or macOS submits it again at login")

    // regression: a development build took the server over from the installed app.
    let installed = "/Applications/Lumiere.app/Contents/Resources/lumiered"
    let build = "/Users/me/Lumiere/build/Lumiere.app/Contents/Resources/lumiered"
    expect(ServerLaunchAgent.binary(in: ServerLaunchAgent.plist(binary: URL(fileURLWithPath: installed))) == installed,
           "the agent's server is read back from its file")
    expect(!ServerLaunchAgent.mayClaim(thisBinary: build, existingBinary: installed, loadedBinary: nil, exists: { _ in true }),
           "regression: a build copy leaves an installed server serving")
    expect(ServerLaunchAgent.mayClaim(thisBinary: installed, existingBinary: build, loadedBinary: build, exists: { _ in true }),
           "the installed app always takes it back")
    expect(ServerLaunchAgent.mayClaim(thisBinary: build, existingBinary: installed, loadedBinary: nil, exists: { _ in false }),
           "an installed server that is gone does not hold the agent")
    expect(ServerLaunchAgent.mayClaim(thisBinary: build, existingBinary: nil, loadedBinary: nil, exists: { _ in true }),
           "with no agent, any copy may start one")

    // regression: a build copy opened with a home folder of its own found no agent file
    // there, and took the running server over.
    expect(!ServerLaunchAgent.mayClaim(thisBinary: build, existingBinary: nil, loadedBinary: installed, exists: { _ in true }),
           "regression: a build copy leaves the installed server that is running alone, with no file to go by")
    expect(ServerLaunchAgent.mayClaim(thisBinary: build, existingBinary: nil, loadedBinary: build, exists: { _ in true }),
           "its own running server does not stand in its way")
    expect(source.contains("loadedBinary: await job()?.program"), "regression: what launchd is running is asked about")
}

