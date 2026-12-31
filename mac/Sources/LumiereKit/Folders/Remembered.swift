/// Keeps the last answer until what it was worked out from changes. A page asks for its order at every redraw, and
/// sorting 500 names each time held the window. Not observed: keeping an answer redraws nothing.
@MainActor
public final class Remembered<Key: Equatable, Value> {
    private var last: (key: Key, value: Value)?

    public init() {}

    /// An array or dictionary nobody changed is the same storage, so comparing the keys costs next to nothing.
    public func value(for key: Key, _ work: () -> Value) -> Value {
        if let last, last.key == key { return last.value }
        let value = work()
        last = (key, value)
        return value
    }
}
