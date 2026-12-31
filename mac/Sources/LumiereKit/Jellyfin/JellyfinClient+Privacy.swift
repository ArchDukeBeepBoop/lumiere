import Foundation

/// Lumiere's server: which libraries are private, and which the naming pass
/// leaves alone. Kept on the server so the phone and TV follow the Mac.
public extension JellyfinClient {
    /// Tells the server what is private, which of it to leave out of look-ups, and whether the
    /// desktop widget may ask, until it has all three or the task is cancelled. Told once and a
    /// failure let go, a library made private while the server was away stayed on the phone and
    /// the TV until the next launch here. `widget` is nil when nobody has chosen.
    func keepTelling(privateLibraries ids: Set<String>, lookupSkipped: Set<String>, widget: Bool?,
                     every delay: @Sendable (Int) -> TimeInterval) async {
        var missing = [
            ("Lumiere/Private", ["Libraries": ids.sorted()] as [String: any Sendable]),
            ("Lumiere/Metadata/Skip", ["Libraries": lookupSkipped.sorted()]),
        ]
        if let widget { missing.append(("Lumiere/Widget/Enabled", ["Enabled": widget])) }
        var attempt = 0
        while !missing.isEmpty, !Task.isCancelled {
            var left: [(String, [String: any Sendable])] = []
            for (path, body) in missing where await !has(path, body) { left.append((path, body)) }
            missing = left
            if missing.isEmpty { return }
            try? await Task.sleep(for: .seconds(delay(attempt)))
            attempt += 1
        }
    }

    /// Whether the server has it, or will never take it: one without the route, or signed out.
    private func has(_ path: String, _ body: [String: any Sendable]) async -> Bool {
        do {
            try await sendVoid(path: path, method: "POST", body: try JSONSerialization.data(withJSONObject: body))
            return true
        } catch JellyfinError.unauthorized {
            return true
        } catch {
            return ConnectionState.isRefusedForGood(error)
        }
    }

    /// The private libraries as the server has them. Nil is no answer, not none; a server
    /// that keeps no such list has none.
    func privateLibraries() async -> Set<String>? {
        struct Listed: Decodable, Sendable { let Libraries: [String]? }
        do {
            return Set(try await send(Listed.self, path: "Lumiere/Private").Libraries ?? [])
        } catch JellyfinError.httpError(status: 404, _) {
            return []
        } catch {
            return nil
        }
    }
}
