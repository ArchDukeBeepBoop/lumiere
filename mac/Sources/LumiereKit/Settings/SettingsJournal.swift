import Foundation
import Observation

/// One change to a setting: what it was, what it became, and when.
public struct SettingChange: Codable, Identifiable, Equatable, Sendable {
    public let key: String
    public let before: SettingValue
    public var after: SettingValue
    public var at: Date
    public var id: String { "\(key)|\(at.timeIntervalSince1970)" }
}

/// What was changed lately, wherever it was changed: here, in the player, in a menu
/// or by the setup guide. Kept with each room's own settings, as they are.
@MainActor
@Observable
public final class SettingsJournal {
    public static let shared = SettingsJournal()
    public nonisolated static let storageKey = "settingsHistory"
    static let kept = 40
    /// Trying three sizes in a row is one change.
    static let sameSitting: TimeInterval = 10 * 60

    public private(set) var changes: [SettingChange] = []
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var known: [String: SettingValue]?
    @ObservationIgnored private var observer: NSObjectProtocol?
    @ObservationIgnored private var pending: Task<Void, Never>?

    public init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    /// Begins to watch. Before this nothing is recorded, so what a launch puts back
    /// into place is not taken for a choice.
    public func start() {
        guard known == nil else { return }
        rebase()
        observer = NotificationCenter.default.addObserver(
            forName: UserDefaults.didChangeNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.soon() }
            }
    }

    private func soon() {
        guard pending == nil else { return }
        pending = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(700))
            self?.pending = nil
            self?.settle()
        }
    }

    /// Writes down what differs from last time.
    public func settle(now: Date = Date()) {
        guard let known else { return }
        let current = values()
        var updated = changes
        for (key, after) in current {
            guard let before = known[key], before != after else { continue }
            if let index = updated.firstIndex(where: { $0.key == key }), now.timeIntervalSince(updated[index].at) < Self.sameSitting {
                var change = updated.remove(at: index)
                (change.after, change.at) = (after, now)
                if change.before != after { updated.insert(change, at: 0) }
            } else {
                updated.insert(SettingChange(key: key, before: before, after: after, at: now), at: 0)
            }
        }
        self.known = current
        guard updated != changes else { return }
        changes = Array(updated.prefix(Self.kept))
        if let data = try? JSONEncoder().encode(changes) { defaults.set(data, forKey: Self.storageKey) }
    }

    /// Takes things as they are, recording nothing: another room's settings came in.
    public func rebase() {
        known = values()
        changes = defaults.data(forKey: Self.storageKey).flatMap { try? JSONDecoder().decode([SettingChange].self, from: $0) } ?? []
    }

    /// Around a change of room: what was pending belongs to the room being left.
    func acrossRooms(_ swap: () -> Void) {
        guard known != nil else { return swap() }
        settle()
        swap()
        rebase()
    }

    /// Sizes are dragged, not chosen, and would fill the list.
    private func values() -> [String: SettingValue] {
        var found: [String: SettingValue] = [:]
        for setting in SettingsBook.all {
            if case .elsewhere = setting.control { continue }
            found[setting.key] = setting.value(in: defaults)
        }
        return found
    }
}
