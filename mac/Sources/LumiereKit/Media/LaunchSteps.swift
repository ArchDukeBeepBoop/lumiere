import Foundation

/// Which step of a launch held it up.
///
/// Two launches (2026-12-17 and 12-18) took 46 s against the usual second, and
/// the log could say only that 45 s passed between reaching the server and
/// reading the cached libraries — four steps, none named. Each step now reports
/// itself when it is slow, so the next one says which.
public enum LaunchSteps {
    public static let slowSeconds: TimeInterval = 2

    /// The log line for a step, or nil when it was quick enough to say nothing.
    public static func line(_ step: String, seconds: TimeInterval) -> String? {
        guard seconds >= slowSeconds else { return nil }
        return String(format: "[launch] slow step: %@ took %.1fs", step, seconds)
    }
}
