/// Positions as the server counts them: ten million to the second.
public enum Ticks {
    /// nil for what is no position. A broken stream can report one that is not a number,
    /// and `Int64` of that stops the app.
    public static func from(seconds: Double) -> Int64? {
        let ticks = seconds * 10_000_000
        guard ticks.isFinite, abs(ticks) < 9e18 else { return nil }
        return Int64(max(0, ticks))
    }
}
