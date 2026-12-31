import Foundation

/// What launchd says about the server's job, from `launchctl print`.
///
/// The output is meant for people, not programs, but it is the only place the
/// state, the pid and the last exit status are all available without
/// privileges. Only a few lines are read, and anything unexpected reads as "not
/// running", which is the safe direction: the app then checks the port before
/// doing anything.
public struct LaunchdJob: Equatable, Sendable {
    public var running: Bool
    public var pid: Int?
    /// nil before the job has ever exited.
    public var lastExit: Int?
    /// launchd tried to start it and could not: "job state = spawn failed".
    public var spawnFailed: Bool
    /// The server it runs, by its path.
    public var program: String?

    public init(running: Bool, pid: Int? = nil, lastExit: Int? = nil, spawnFailed: Bool = false,
                program: String? = nil) {
        self.running = running
        self.pid = pid
        self.lastExit = lastExit
        self.spawnFailed = spawnFailed
        self.program = program
    }

    /// Loaded, but launchd will not start it until it is loaded anew: every spawn
    /// fails (78, EX_CONFIG), and kickstarting it only fails again. For the old
    /// `SMAppService` job that was every install — the job kept the old build's
    /// signature (2026-11-09). For the agent file it means the program it names
    /// is not there: the app moved, or was mid-install. Either way the cure is
    /// to write the file again and reload it. See `ServerLaunchAgent`.
    public var needsReregistering: Bool {
        !running && (spawnFailed || lastExit == 78)
    }

    /// Pure.
    public static func parse(_ output: String) -> LaunchdJob {
        var job = LaunchdJob(running: false)
        for raw in output.split(separator: "\n") {
            let line = raw.trimmingCharacters(in: .whitespaces)
            // Only the job's own top-level fields: nested blocks repeat names.
            guard raw.hasPrefix("\t"), !raw.hasPrefix("\t\t") else { continue }
            if line.hasPrefix("state = ") {
                job.running = line.dropFirst("state = ".count) == "running"
            } else if line.hasPrefix("pid = ") {
                job.pid = Int(line.dropFirst("pid = ".count))
            } else if line.hasPrefix("last exit code = ") {
                // "78: EX_CONFIG" — the number leads, a name may follow. Read
                // whole, the name made every such exit unreadable.
                let value = line.dropFirst("last exit code = ".count)
                job.lastExit = Int(value.prefix { $0.isNumber })
            } else if line.hasPrefix("job state = ") {
                job.spawnFailed = line.dropFirst("job state = ".count) == "spawn failed"
            } else if line.hasPrefix("program = ") {
                job.program = String(line.dropFirst("program = ".count))
            }
        }
        return job
    }
}

/// Waits for launchd to finish removing a job after `bootout`.
///
/// `launchctl bootout` returns before the job is gone, and loading a job under
/// a label launchd is still tearing down fails. (For the old `SMAppService` job
/// it attached to the dying record instead, the one tied to the old app's
/// signature, so the server kept failing with 78 after the 2026-11-11 install.)
///
/// - Returns: true once `exists` reports the job gone; false if it never did,
///   in which case loading is still attempted rather than leaving it down.
public func waitUntilGone(attempts: Int = 50,
                          exists: @Sendable () async -> Bool,
                          pause: @Sendable () async -> Void) async -> Bool {
    for _ in 0..<attempts {
        if await !exists() { return true }
        await pause()
    }
    return false
}

/// While a start is being watched, when to look at launchd again and load the
/// job anew.
///
/// Control loaded the job once, then waited ninety seconds for an answer with
/// its regular check standing aside — so a job that could not spawn was never
/// seen again, and the 2026-11-11 installs left the server down past the
/// installer's minute. Every five seconds it is looked at, and loaded again a
/// few times. (Then it was the `SMAppService` job's stale signature; the agent
/// file has none, and this remains for a program that is briefly missing.)
public enum StaleJobRetry {
    /// Watch ticks are 250 ms; this is every five seconds.
    public static let everyTicks = 20
    public static let maxAttempts = 6

    public static func shouldReregister(tick: Int, attempts: Int, job: LaunchdJob?) -> Bool {
        tick > 0 && tick % everyTicks == 0 && attempts < maxAttempts
            && job?.needsReregistering == true
    }
}
