import ControlCore
import Foundation

/// Agent mode: the same switch, worked through launchd. See ServerAgent.
extension ServerProcess {

    /// Chooses the mode, once, at launch: the agent when launchd loads it, a
    /// child process otherwise.
    ///
    /// Settings are written first, always. Loading the agent starts the server
    /// at once (RunAtLoad), and a server that starts before the file exists
    /// takes its own defaults — on 2026-11-09 the first one began moving 11 GB
    /// of pictures off the media drive to the Mac's own disk before it was
    /// stopped, twenty seconds in, with nothing yet moved.
    func setUp() async {
        writeSettings()
        agentProblem = await ServerAgent.install()
        mode = agentProblem == nil ? .agent : .child
    }

    /// What Settings chose, where the server will read it at its next start.
    func writeSettings() {
        try? ServerFiles.writeSettings(
            backupMirror: BackupRestorer.mirrorPath,
            cache: UserDefaults.standard.string(forKey: PictureFolder.key))
    }

    func agentStart(fresh: Bool) {
        userStopped = false
        libraryMissing = false
        writeSettings()
        if fresh { try? ServerFiles.requestFreshStart() }
        state = .starting
        Task {
            // A job an install unloaded cannot be kickstarted; loading it again
            // starts it (RunAtLoad). And one launchd cannot spawn — its program
            // missing, the app moved — only fails again if kickstarted.
            let job = await ServerAgent.job()
            if job == nil || job?.needsReregistering == true {
                agentProblem = await ServerAgent.reload()
            }
            await ServerAgent.kickstart(kill: fresh)
            watchUntilListening()
        }
    }

    /// During a watched start: loads a job launchd cannot spawn again. Returns 1
    /// when it did, for the caller's attempt count. See StaleJobRetry.
    func reregisterIfStale(tick: Int, attempts: Int) async -> Int {
        guard tick > 0, tick % StaleJobRetry.everyTicks == 0 else { return 0 }
        let job = await ServerAgent.job()
        guard StaleJobRetry.shouldReregister(tick: tick, attempts: attempts, job: job) else { return 0 }
        agentProblem = await ServerAgent.reload()
        await ServerAgent.kickstart(kill: false)
        return 1
    }

    func agentStop() {
        userStopped = true
        probe?.cancel()
        probe = nil
        state = .stopped
        Task { await ServerAgent.terminate() }
    }

    /// False when the job is still there after ten seconds.
    func agentStopAndWait() async -> Bool {
        userStopped = true
        probe?.cancel()
        probe = nil
        state = .stopped
        await ServerAgent.terminate()
        for _ in 0..<100 {
            guard let job = await ServerAgent.job(), job.running else { return true }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return false
    }

    func agentRestart() async {
        userStopped = false
        libraryMissing = false
        writeSettings()
        state = .starting
        await ServerAgent.kickstart(kill: true)
        watchUntilListening()
    }

    /// Brings the menu's picture in line with what is really happening, each
    /// beat: whether it answers, whether it refused, what launchd says. Returns
    /// whether it answered, so the watchdog need not ask the same again.
    @discardableResult
    func sync() async -> Bool {
        guard mode == .agent else { return state == .running ? await isLive() : false }
        if state == .starting, probe != nil { return false } // a start is being watched
        if await isLive() {
            libraryMissing = false
            if state != .running { state = .running }
            return true
        }
        await explainSilence()
        return false
    }

    private func explainSilence() async {
        if let why = ServerFiles.refusal() {
            libraryMissing = true
            state = .failed(why)
            return
        }
        let job = await ServerAgent.job()
        // Loaded but unable to spawn: written and loaded again, and started, unless
        // the person stopped it. Reporting "status 78" and waiting is what kept
        // the server down — launchd does not retry a job it cannot spawn.
        if job?.needsReregistering == true, !userStopped {
            agentStart(fresh: false)
            return
        }
        if job?.running == true {
            // Up but silent: if it was serving, the watchdog decides; if not,
            // launchd is bringing it back.
            if state != .running { state = .starting }
            return
        }
        if userStopped {
            state = .stopped
        } else if let code = job?.lastExit, code != 0 {
            state = .failed("The server stopped (status \(code)); launchd restarts it shortly.")
        } else {
            state = .stopped
        }
    }
}
