import Foundation
import Synchronization
import AppKit
import CMPV
import LumiereKit

/// The C-facing half of `MPVEngine`: option and property plumbing, event
/// translation, and the view mpv draws into. Split out to keep the engine itself
/// readable as playback logic.
extension MPVEngine {

    // MARK: - Options and properties

    func setOption(_ name: String, _ value: String) {
        guard let handle else { return }
        let status = name.withCString { key in
            value.withCString { val in
                mpv_set_option_string(handle, key, val)
            }
        }
        // A rejected option is why a video output silently does nothing. Never
        // discard the status. Except for scripting, which our build leaves out.
        if status < 0, !(status == MPV_ERROR_OPTION_NOT_FOUND.rawValue && ["osc", "ytdl", "load-scripts"].contains(name)) {
            Diagnostics.log("[mpv] option \(name)=\(value) rejected: \(errorText(status))")
        }
    }

    /// Never waits. The main thread must not block on mpv: under Metal, mpv's
    /// video output does part of its setup on the main thread and waits for it,
    /// while its core waits for the video output — so a main thread waiting on
    /// the core was a three-way deadlock, and the app hung on the first video
    /// (sampled live, 2026-12-01). A rejection arrives as a reply event and is
    /// logged there (`MPVEngine.startEventPump`).
    func setProperty(_ name: String, _ value: String) {
        guard let handle else { return }
        let status = name.withCString { key in
            value.withCString { val in
                var pointer: UnsafePointer<CChar>? = val
                return mpv_set_property_async(handle, 0, key, MPV_FORMAT_STRING, &pointer)
            }
        }
        if status < 0 {
            Diagnostics.log("[mpv] property \(name)=\(value) not sent: \(errorText(status))")
        }
    }

    /// Where questions to mpv are asked: off the main thread, which awaits the
    /// answer instead of blocking on it. See `setProperty`. Serial, and drained
    /// before a handle is destroyed (`drainQueries`).
    nonisolated static let queries = DispatchQueue(label: "com.lumiere.mpv-queries", qos: .userInitiated)

    nonisolated static func drainQueries() { queries.sync {} }

    private func ask<T: Sendable>(_ body: @escaping @Sendable (OpaquePointer) -> T?) async -> T? {
        guard let handle else { return nil }
        let box = MPVHandleBox(raw: handle)
        return await withCheckedContinuation { continuation in
            Self.queries.async { continuation.resume(returning: body(box.raw)) }
        }
    }

    func errorText(_ code: Int32) -> String {
        mpv_error_string(code).map { String(cString: $0) } ?? "error \(code)"
    }

    func stringProperty(_ name: String) async -> String? {
        await ask { handle in
            guard let raw = mpv_get_property_string(handle, name) else { return nil }
            defer { mpv_free(raw) }
            return String(cString: raw)
        }
    }

    func intProperty(_ name: String) async -> Int64? {
        await ask { handle in
            var value: Int64 = 0
            return mpv_get_property(handle, name, MPV_FORMAT_INT64, &value) >= 0 ? value : nil
        }
    }

    func doubleProperty(_ name: String) async -> Double? {
        await ask { handle in
            var value: Double = 0
            return mpv_get_property(handle, name, MPV_FORMAT_DOUBLE, &value) >= 0 ? value : nil
        }
    }

    /// Never waits; see `setProperty`.
    func command(_ arguments: [String]) {
        guard let handle else { return }
        command(arguments, on: handle, async: true)
    }

    /// Queues a command and returns at once. mpv copies the arguments before
    /// returning, so the strings need only outlive the call.
    ///
    /// For the transport commands issued while a hand is on a control — a seek
    /// per drag event — where a synchronous `mpv_command` would park the main
    /// thread until the core got round to it, and the core is sometimes busy
    /// for longer than a frame.
    func commandAsync(_ arguments: [String]) {
        guard let handle else { return }
        command(arguments, on: handle, async: true)
    }

    func command(_ arguments: [String], on handle: OpaquePointer, async: Bool = false) {
        // mpv wants a NULL-terminated array of C strings that outlive the call.
        // strdup'd rather than borrowed from Swift Strings, whose buffers are
        // only valid inside `withCString`.
        let owned: [UnsafeMutablePointer<CChar>?] = arguments.map { strdup($0) }
        defer { owned.forEach { free($0) } }

        var borrowed: [UnsafePointer<CChar>?] = owned.map { pointer in
            pointer.map { UnsafePointer<CChar>($0) }
        }
        borrowed.append(nil)
        let status = borrowed.withUnsafeMutableBufferPointer { buffer in
            async ? mpv_command_async(handle, 0, buffer.baseAddress)
                  : mpv_command(handle, buffer.baseAddress)
        }
        if status < 0 {
            Diagnostics.log(
                "[mpv] command \(arguments.first ?? "?") failed: \(errorText(status))"
            )
        }
    }

    /// Routes mpv's own log lines into the app's diagnostics.
    ///
    /// Without this, a failure inside mpv — a video output that cannot
    /// initialise, a codec it will not open — is completely silent, which is how
    /// this engine first appeared to "work" while decoding nothing.
    func forwardLogMessages(_ message: String, level: String) {
        Diagnostics.log("[mpv/\(level)] \(message.trimmingCharacters(in: .newlines))")
    }

}

/// Carries the mpv handle onto the event thread.
///
/// `OpaquePointer` is not Sendable, and libmpv's contract is specific: every API
/// call is thread-safe except `mpv_wait_event`, which must be serialised per
/// handle. Only the event pump calls it, so this is stating a documented
/// invariant rather than waiving one.
/// The renderer a closing engine handed to its event thread.
final class ClosingRenderer: Sendable {
    private let slot = Mutex<MPVRenderer?>(nil)
    private let host = Mutex<MPVHostView?>(nil)
    func hand(_ renderer: MPVRenderer?) { slot.withLock { $0 = renderer } }
    var renderer: MPVRenderer? { slot.withLock { $0 } }
    /// Held until mpv is destroyed: under Metal it draws into this view.
    func keep(_ view: MPVHostView) { host.withLock { $0 = view } }
    /// Let go on the main thread, where a view may be freed.
    func releaseView() {
        let view = host.withLock { held -> MPVHostView? in defer { held = nil }; return held }
        guard let view else { return }
        DispatchQueue.main.async { _ = view }
    }
}

struct MPVHandleBox: @unchecked Sendable {
    let raw: OpaquePointer
}

/// A libmpv event, translated into something Sendable before it crosses threads.
///
/// The raw `mpv_event` and its payload are only valid until the next
/// `mpv_wait_event` on that handle, so nothing may hold on to the pointer.
enum MPVEvent: Sendable {
    case timePosition(Double)
    case duration(Double)
    case paused(Bool)
    case endReached
    case tracksChanged
    case fileLoaded
    /// mpv has finished a seek and is showing the frame it landed on.
    case playbackRestarted
    case error(String)
    case logMessage(String, String)
    case ignored

    init(_ event: mpv_event) {
        switch event.event_id {
        case MPV_EVENT_PROPERTY_CHANGE:
            guard let raw = event.data?.assumingMemoryBound(to: mpv_event_property.self) else {
                self = .ignored
                return
            }
            let property = raw.pointee
            let name = property.name.map { String(cString: $0) } ?? ""

            switch (name, property.format) {
            case ("time-pos", MPV_FORMAT_DOUBLE):
                self = .timePosition(property.data?.assumingMemoryBound(to: Double.self).pointee ?? 0)
            case ("duration", MPV_FORMAT_DOUBLE):
                self = .duration(property.data?.assumingMemoryBound(to: Double.self).pointee ?? 0)
            case ("pause", MPV_FORMAT_FLAG):
                self = .paused((property.data?.assumingMemoryBound(to: Int32.self).pointee ?? 0) != 0)
            case ("eof-reached", MPV_FORMAT_FLAG):
                let reached = (property.data?.assumingMemoryBound(to: Int32.self).pointee ?? 0) != 0
                self = reached ? .endReached : .ignored
            case ("track-list/count", MPV_FORMAT_INT64):
                self = .tracksChanged
            default:
                self = .ignored
            }

        case MPV_EVENT_LOG_MESSAGE:
            guard let raw = event.data?.assumingMemoryBound(to: mpv_event_log_message.self) else {
                self = .ignored
                return
            }
            let text = raw.pointee.text.map { String(cString: $0) } ?? ""
            let level = raw.pointee.level.map { String(cString: $0) } ?? "info"
            self = .logMessage(text, level)

        case MPV_EVENT_FILE_LOADED:
            self = .fileLoaded

        case MPV_EVENT_PLAYBACK_RESTART:
            self = .playbackRestarted

        case MPV_EVENT_END_FILE:
            guard let raw = event.data?.assumingMemoryBound(to: mpv_event_end_file.self) else {
                self = .ignored
                return
            }
            switch raw.pointee.reason {
            case MPV_END_FILE_REASON_EOF:
                self = .endReached
            case MPV_END_FILE_REASON_ERROR:
                let code = raw.pointee.error
                let message = mpv_error_string(code).map { String(cString: $0) } ?? "unknown error"
                self = .error(message)
            default:
                self = .ignored
            }

        default:
            self = .ignored
        }
    }
}
