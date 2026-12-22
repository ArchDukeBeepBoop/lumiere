import ControlCore
import Foundation

/// Starting, stopping and watching `lumiered`.
///
/// Normally a launchd agent (`Mode.agent`, see ServerProcess+Agent.swift):
/// launchd starts it at login, restarts it after a crash, and keeps it serving
/// when this app quits. This was once a deliberate trade the other way — a
/// child process, so the menu could read its exit status — and the cost of
/// that trade was every bug of 2026-10 and 2026-11: a menu app that crashed
/// took the server with it, and only the menu app could bring it back. What
/// the exit status used to say, the server now writes down (the refusal file)
/// or launchd keeps (`launchctl print`).
///
/// A child process (`Mode.child`) remains for one case: macOS declining to
/// load the agent. Then quitting this app stops the server, as it did.
@MainActor
@Observable
final class ServerProcess {

    enum State: Equatable {
        case stopped
        case starting
        case running
        /// Exited on its own. The reason is kept because a server that refuses to
        /// start is the one moment a menu bar app has to explain itself — the
        /// usual causes are a port already in use and a missing database, and
        /// both are fixable if you are told which.
        case failed(String)
    }

    var state: State = .stopped {
        didSet {
            // When it started serving, for the uptime in the menu. Set on the
            // transition rather than by each caller, so adopting a server that
            // was already running and starting a fresh one agree.
            if state == .running, oldValue != .running { startedAt = Date() }
            if state != .running { startedAt = nil }
        }
    }
    private(set) var startedAt: Date?
    /// The server refused to start because its library is gone while a backup
    /// or its witness says there was one. The menu offers Restore and Start
    /// Fresh rather than a restart, which would only be refused again.
    var libraryMissing = false
    /// Whether the process is this app's own. An adopted server — one started
    /// from a terminal — is reported when it stops answering, never signalled.
    var ownsProcess: Bool { mode == .agent || process != nil }
    /// The last few log lines, for the "why did it stop" case.
    private(set) var recentLog: [String] = []

    enum Mode { case agent, child }
    /// Set once at launch by `setUp()`.
    var mode: Mode = .child
    /// Why the agent could not be used, for Settings; nil when it is.
    var agentProblem: String?
    /// The person stopped it: a stopped job is then "Off", not "Stopped".
    var userStopped = false

    private var process: Process?
    var probe: Task<Void, Never>?

    /// Where the server binary lives: inside this app bundle.
    ///
    /// Bundled rather than found on PATH so the controller always runs the server
    /// it was built against. A `lumiered` from six months ago on $PATH, answering
    /// an app that expects today's endpoints, is a failure that looks like a bug
    /// in the client.
    static var binaryURL: URL? {
        Bundle.main.url(forResource: "lumiered", withExtension: nil)
    }

    let address = URL(string: "http://127.0.0.1:8098")!

    /// Starts the server — or takes over the one already answering on 8098.
    ///
    /// Never a second. On 2026-11-09 this app lost track of a healthy server
    /// and started another, which could not bind the port, exited, was
    /// restarted, and was given up on after five tries — while the first went
    /// on serving, unseen. A server that answers is adopted instead. Start
    /// Fresh skips the check: it is a restart with a flag, never an adoption.
    func start(fresh: Bool = false) {
        guard state != .running, state != .starting, process?.isRunning != true else { return }
        if mode == .agent {
            agentStart(fresh: fresh)
            return
        }
        state = .starting
        if fresh {
            launch(fresh: true)
            return
        }
        Task {
            if await isLive() {
                state = .running
                return
            }
            launch(fresh: false)
        }
    }

    private func launch(fresh: Bool) {
        guard let binary = ServerProcess.binaryURL else {
            state = .failed("The server binary is missing from this app.")
            return
        }

        let task = Process()
        task.executableURL = binary
        // The server's own defaults are the values for this machine; only what
        // the person chose in Settings is passed, and Start Fresh when asked.
        var arguments: [String] = []
        if let mirror = BackupRestorer.mirrorFolder {
            arguments += ["-backup-mirror", mirror.path]
        }
        if let pictures = UserDefaults.standard.string(forKey: PictureFolder.key), !pictures.isEmpty {
            arguments += ["-cache", pictures]
        }
        if fresh { arguments.append("-start-fresh") }
        task.arguments = arguments
        libraryMissing = false

        let pipe = Pipe()
        task.standardOutput = pipe
        task.standardError = pipe
        pipe.fileHandleForReading.readabilityHandler = { [weak self] handle in
            let chunk = handle.availableData
            guard !chunk.isEmpty, let text = String(data: chunk, encoding: .utf8) else { return }
            Task { @MainActor [weak self] in self?.absorb(text) }
        }

        task.terminationHandler = { [weak self] finished in
            let which = ObjectIdentifier(finished)
            let status = finished.terminationStatus
            Task { @MainActor [weak self] in
                self?.finished(which, status: status)
            }
        }

        do {
            try task.run()
        } catch {
            state = .failed(error.localizedDescription)
            return
        }
        process = task
        state = .starting
        watchUntilListening()
    }

    func stop() {
        if mode == .agent {
            agentStop()
            return
        }
        probe?.cancel()
        probe = nil
        // SIGTERM, not SIGKILL: the server drains in-flight requests and closes
        // its database cleanly. Killing it mid-write is how a library ends up
        // needing a recovery pass on next start.
        process?.terminate()
        process = nil
        state = .stopped
    }

    /// Stop, wait for the old process to let go of the port and the database,
    /// then start. Waiting is the point: a start issued straight after a stop
    /// races the old server for 8098 and loses with "address already in use".
    func restart() async {
        if mode == .agent {
            await agentRestart()
            return
        }
        await stopAndWait()
        start()
    }

    /// Stops the server and waits for it to be gone, so its database file
    /// is closed before anything replaces it.
    func stopAndWait() async {
        if mode == .agent {
            await agentStopAndWait()
            return
        }
        let running = process
        stop()
        for _ in 0..<100 where running?.isRunning == true {
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

    /// Poll until the server answers, so "running" means *serving* rather than
    /// *spawned*. The two are several hundred milliseconds apart while SQLite
    /// opens a 300 MB database, and a green dot that arrives before the server
    /// can answer is worse than no dot.
    func watchUntilListening() {
        probe?.cancel()
        probe = Task { [weak self] in
            guard let self else { return }
            // Ninety seconds, by liveness. Ten was too few the first time after
            // login: the media drive spinning up held startup for twelve and a
            // half, and the server was called dead while it was nearly ready.
            var retries = 0
            for tick in 0..<360 {
                if Task.isCancelled { return }
                if self.mode == .agent { retries += await self.reregisterIfStale(tick: tick, attempts: retries) }
                if await self.isLive() {
                    self.state = .running
                    return
                }
                try? await Task.sleep(for: .milliseconds(250))
            }
            if case .starting = self.state {
                self.state = .failed("The server did not answer within ninety seconds.")
            }
        }
    }

    func isAnswering() async -> Bool {
        var request = URLRequest(url: address.appending(path: "System/Info/Public"))
        request.timeoutInterval = 2
        guard let (_, response) = try? await URLSession.shared.data(for: request),
              let http = response as? HTTPURLResponse else { return false }
        return http.statusCode == 200
    }

    /// Liveness: does the process answer HTTP at all, within five seconds?
    ///
    /// `/health/live` touches no lock and no database, so a busy library
    /// cannot make it slow. Any HTTP answer counts, a 404 from a server too
    /// old to have the route included: liveness is "the process answers",
    /// and only no answer at all is a miss.
    func isLive() async -> Bool {
        var request = URLRequest(url: address.appending(path: "health/live"))
        request.timeoutInterval = 5
        guard let (_, response) = try? await URLSession.shared.data(for: request) else { return false }
        return response is HTTPURLResponse
    }

    /// Writes why this app acted into the server's own log, so a restart is
    /// never a gap with no explanation in the one place anyone will look.
    func note(_ reason: String) {
        let stamp = Date().formatted(.iso8601.year().month().day().time(includingFractionalSeconds: true))
        let line = "time=\(stamp) level=WARN msg=\"LumiereControl: \(reason)\"\n"
        guard let handle = try? FileHandle(forWritingTo: LibraryMonitor.logFile) else { return }
        defer { try? handle.close() }
        _ = try? handle.seekToEnd()
        try? handle.write(contentsOf: Data(line.utf8))
    }

    /// Gives up on a server that will not stay up, with the reason shown.
    func giveUp(_ reason: String) {
        stop()
        state = .failed(reason)
    }

    /// Adopt a server that is already running — one started from a terminal, or
    /// left behind by a previous run of this app. Without this the menu would
    /// offer to start a second one and report a port clash as a failure.
    func adoptIfAlreadyRunning() async {
        guard state == .stopped, await isAnswering() else { return }
        state = .running
    }

    private func absorb(_ text: String) {
        for line in text.split(separator: "\n") {
            recentLog.append(String(line))
        }
        recentLog = Array(recentLog.suffix(40))
    }

    /// One process exited. Only the current one's exit says anything about the
    /// server: an old one finishing its shutdown after a restart used to mark
    /// the new one failed and drop this app's hold on it.
    private func finished(_ which: ObjectIdentifier, status: Int32) {
        guard let current = process, ObjectIdentifier(current) == which else { return }
        process = nil
        probe?.cancel()
        // A refused library exits 0 and says why in a file (see ServerFiles).
        if let why = ServerFiles.refusal() {
            libraryMissing = true
            state = .failed(why)
            return
        }
        if status == 0 {
            state = .stopped
            return
        }
        state = .failed(reasonFromLog() ?? "The server stopped (status \(status)).")
    }

    /// The server's own last error line beats a status code. "bind: address
    /// already in use" tells you what to do; "status 1" does not.
    private func reasonFromLog() -> String? {
        guard let line = recentLog.last(where: { $0.contains("level=ERROR") }) else { return nil }
        guard let range = line.range(of: "msg=") else { return line }
        return String(line[range.upperBound...])
            .replacingOccurrences(of: "\"", with: "")
    }
}
