import ControlCore
import Darwin
import Foundation
import LumiereKit
import ServiceManagement

/// The server as a launchd agent: `com.lumiere.lumiered`, from an agent file this
/// app writes to `~/Library/LaunchAgents`. Why a file and not `SMAppService`, which
/// it was until 2026-11-16: see `ServerLaunchAgent`.
///
/// launchd starts it at login, restarts it when it crashes, and keeps it
/// serving whether or not this app is open — the television does not care
/// about a menu bar app. This app becomes the switch: start is `kickstart`,
/// stop is a SIGTERM the server answers by exiting 0 (which launchd leaves
/// stopped), restart is `kickstart -k`.
enum ServerAgent {
    static let label = ServerLaunchAgent.label
    static var domain: String { "gui/\(getuid())" }
    static var target: String { "\(domain)/\(label)" }
    static var plistURL: URL {
        ServerLaunchAgent.plistURL(home: FileManager.default.homeDirectoryForCurrentUser)
    }
    /// The server inside this copy of the app, wherever it was opened from.
    static var binary: URL {
        Bundle.main.bundleURL.appendingPathComponent("Contents/Resources/lumiered")
    }

    /// Writes the agent file if it is missing or names another copy of the server,
    /// and loads it. nil when it is ready to use, otherwise what stands in the way,
    /// in words for Settings.
    ///
    /// Loading starts the server at once (RunAtLoad), so the settings file has to
    /// be written before this is called. See `ServerProcess.setUp`.
    static func install() async -> String? {
        await retireOldRegistration()
        let wanted = ServerLaunchAgent.plist(binary: binary)
        let existing = try? Data(contentsOf: plistURL)
        // A development copy leaves an installed server where it is. See `mayClaim`.
        let claims = ServerLaunchAgent.mayClaim(
            thisBinary: binary.path, existingBinary: ServerLaunchAgent.binary(in: existing),
            loadedBinary: await job()?.program,
            exists: { FileManager.default.fileExists(atPath: $0) })
        if !claims {
            Diagnostics.log("[server] this copy is not installed; the installed server keeps serving")
        }
        if claims, ServerLaunchAgent.needsWriting(existing: existing, wanted: wanted) {
            // A loaded job keeps the program it was loaded with: out of launchd
            // first, or the new file would not be read until the next login.
            if await job() != nil { await bootout() }
            do {
                try FileManager.default.createDirectory(
                    at: plistURL.deletingLastPathComponent(), withIntermediateDirectories: true)
                try wanted.write(to: plistURL, options: .atomic)
            } catch {
                return "The server could not be set up to run on its own: \(error.localizedDescription)"
            }
        }
        guard await job() == nil else { return nil }
        let (status, output) = await launchctl(["bootstrap", domain, plistURL.path])
        if status == 0 { return nil }
        if await job() != nil { return nil }
        // Turned off under Login Items is the usual cause: launchd refuses a job
        // the person disabled there, and saying where beats a silent fallback.
        let detail = output.trimmingCharacters(in: .whitespacesAndNewlines)
        return "macOS would not start the server on its own (\(detail.isEmpty ? "status \(status)" : detail)). "
            + "Allow “lumiered” in System Settings › General › Login Items › Allow in the Background."
    }

    /// Out of launchd, then written and loaded again: the way back for a job that
    /// cannot spawn, or one an install booted out.
    static func reload() async -> String? {
        await bootout()
        return await install()
    }

    /// What launchd reports about the job; nil when it has no such job.
    static func job() async -> LaunchdJob? {
        let (status, output) = await launchctl(["print", target])
        return status == 0 ? LaunchdJob.parse(output) : nil
    }

    /// Starts it, or with `kill` stops the running one first and starts anew.
    static func kickstart(kill: Bool) async {
        _ = await launchctl(kill ? ["kickstart", "-k", target] : ["kickstart", target])
    }

    /// SIGTERM: the server drains, closes its database and exits 0, and launchd
    /// leaves a successful exit alone until the next login or kickstart.
    static func terminate() async {
        _ = await launchctl(["kill", "SIGTERM", target])
    }

    /// Out of launchd, and gone: `bootout` returns before it is. See `waitUntilGone`.
    private static func bootout() async {
        _ = await launchctl(["bootout", target])
        _ = await waitUntilGone(exists: { await job() != nil },
                                pause: { try? await Task.sleep(for: .milliseconds(100)) })
    }

    /// The `SMAppService` registration this app used until 2026-11-16, retired.
    ///
    /// Unregistered, or macOS submits it again at the next login: a second server
    /// fighting this one for the port, or — as on the Mac where it broke — a job
    /// that can never spawn. Booted out of launchd for this session too. Looked at
    /// on every launch because it costs two lookups, and every Mac that ever ran
    /// an older build has one. Its plist stays in the bundle only so that
    /// `SMAppService` can still find the registration to remove.
    private static func retireOldRegistration() async {
        let old = SMAppService.agent(plistName: ServerLaunchAgent.retiredPlistName)
        if old.status == .enabled || old.status == .requiresApproval {
            try? await old.unregister()
        }
        let retired = "\(domain)/\(ServerLaunchAgent.retiredLabel)"
        if await launchctl(["print", retired]).0 == 0 {
            _ = await launchctl(["bootout", retired])
        }
    }

    /// Off the main thread: launchctl is quick, but a menu that waits on a
    /// subprocess is a menu that stutters.
    private static func launchctl(_ arguments: [String]) async -> (Int32, String) {
        await Task.detached(priority: .userInitiated) {
            let process = Process()
            process.executableURL = URL(fileURLWithPath: "/bin/launchctl", isDirectory: false)
            process.arguments = arguments
            let pipe = Pipe()
            process.standardOutput = pipe
            process.standardError = pipe
            do { try process.run() } catch { return (-1, "") }
            let data = pipe.fileHandleForReading.readDataToEndOfFile()
            process.waitUntilExit()
            return (process.terminationStatus, String(decoding: data, as: UTF8.self))
        }.value
    }
}
