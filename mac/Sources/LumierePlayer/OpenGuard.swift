import Foundation
import os
import CMPV
import LumiereKit

/// Asks before mpv opens anything, and refuses what was not asked for.
/// See `OpenedAddress`.
///
/// mpv holds the open until `answer` lets it go on, so every hook event must be
/// answered, on the event thread.
public final class OpenGuard: Sendable {
    private let asked = OSAllocatedUnfairLock(initialState: "")
    private let refusals = OSAllocatedUnfairLock(initialState: 0)

    public init() {}

    /// Before `loadfile`, with exactly the text given to it.
    public func expect(_ address: String) { asked.withLock { $0 = address } }

    public func install(on handle: OpaquePointer) { mpv_hook_add(handle, 0, "on_load", 0) }

    public func answer(_ event: mpv_event, on handle: OpaquePointer) {
        guard let hook = event.data?.assumingMemoryBound(to: mpv_event_hook.self) else { return }
        defer { mpv_hook_continue(handle, hook.pointee.id) }
        guard let raw = mpv_get_property_string(handle, "stream-open-filename") else { return }
        defer { mpv_free(raw) }
        guard !OpenedAddress.mayOpen(String(cString: raw), asked: asked.withLock { $0 }) else { return }
        refusals.withLock { $0 += 1 }
        Diagnostics.log("[mpv] refused an address this file is not allowed to open")
        // Opens as nothing, which mpv reports as a file it cannot play.
        mpv_set_property_string(handle, "stream-open-filename", "null://")
    }
}

extension OpenGuard {
    /// The real mpv, asked both ways: a playlist named .mkv has its address
    /// refused, and an ordinary file still opens. Part of `--smoke-test`, since
    /// the tests cannot load mpv. Nil when both hold, or what went wrong.
    public static func selfTest() -> String? {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere guard é \(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let trap = folder.appendingPathComponent("trap.mkv"), sound = folder.appendingPathComponent("a sound.wav")
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            // Port 9 on this Mac: nothing listens, so even a failure tells nobody.
            try Data("#EXTM3U\n#EXTINF:5,\nhttp://127.0.0.1:9/x.ts\n".utf8).write(to: trap)
            try silence.write(to: sound)
        } catch { return "no temporary folder" }
        let ordinary = play(sound), hidden = play(trap)
        if !ordinary.loaded || ordinary.refused { return "an ordinary file did not open" }
        if hidden.loaded || !hidden.refused { return "a video file made mpv open another address" }
        return nil
    }

    /// A tenth of a second of silence.
    private static var silence: Data {
        func bytes(_ value: UInt32, _ count: Int) -> [UInt8] { (0..<count).map { UInt8(value >> (8 * UInt32($0)) & 0xFF) } }
        let body = [UInt8](repeating: 0, count: 1600)
        return Data(Array("RIFF".utf8) + bytes(1636, 4) + Array("WAVEfmt ".utf8) + bytes(16, 4) + bytes(1, 2) + bytes(1, 2)
            + bytes(8000, 4) + bytes(16000, 4) + bytes(2, 2) + bytes(16, 2) + Array("data".utf8) + bytes(1600, 4) + body)
    }

    /// On a core of its own, with no picture or sound, given as the player gives it.
    private static func play(_ file: URL) -> (loaded: Bool, refused: Bool) {
        guard let handle = mpv_create() else { return (false, false) }
        defer { mpv_terminate_destroy(handle) }
        for (key, value) in [("vo", "null"), ("ao", "null"), ("config", "no"), ("ytdl", "no"), ("load-scripts", "no"), ("idle", "yes")] {
            mpv_set_option_string(handle, key, value)
        }
        guard mpv_initialize(handle) >= 0 else { return (false, false) }
        let openGuard = OpenGuard()
        openGuard.install(on: handle)
        openGuard.expect(file.absoluteString)
        let text = [strdup("loadfile"), strdup(file.absoluteString)]
        defer { text.forEach { free($0) } }
        var command = text.map { UnsafePointer($0) } + [nil]
        mpv_command(handle, &command)
        func refused() -> Bool { openGuard.refusals.withLock { $0 } > 0 }
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            guard let event = mpv_wait_event(handle, 0.2) else { continue }
            switch event.pointee.event_id {
            case MPV_EVENT_HOOK: openGuard.answer(event.pointee, on: handle)
            case MPV_EVENT_FILE_LOADED: return (true, refused())
            case MPV_EVENT_END_FILE where refused(): return (false, true)
            default: break
            }
        }
        return (false, refused())
    }
}
