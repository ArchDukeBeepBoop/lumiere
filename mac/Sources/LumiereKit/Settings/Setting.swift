import Foundation

/// One thing a person can change: its name, its words, its choices and how Lumiere
/// comes. Settings' pages, its search, Reset and the history are all drawn from
/// these, so a setting that is here can be found, tracked and put back.
public struct Setting: Identifiable, Sendable {
    public struct Choice: Sendable, Equatable {
        public let value: SettingValue
        public let title: String
        /// Said under the control while this choice is the one in use.
        public let note: String?
    }

    public enum Control: Sendable {
        case toggle
        case choices([Choice])
        case stepper(ClosedRange<Int>, step: Int, unit: String)
        /// `isReversed`: the stored figure falls as the slider goes right.
        case slider(ClosedRange<Double>, isReversed: Bool)
        case text(prompt: String)
        case swatches
        /// Changed where it is used, such as a size on a grid. Listed here so that it
        /// can be found and put back; the words say where.
        case elsewhere(String)
    }

    /// Another setting that must have one of these values for this one to matter.
    public struct Need: Sendable {
        public let key: String
        public let values: [SettingValue]
    }

    public let key: String
    public let label: String
    public let help: String
    public let control: Control
    public let fallback: SettingValue
    /// What people type for it that is not on screen.
    public let words: String
    /// Shown at once. The rest are one click further, unless changed.
    public let isEveryday: Bool
    public let need: Need?

    public var id: String { key }

    public init(_ key: String, _ label: String, _ help: String, _ control: Control, _ fallback: SettingValue,
                words: String = "", everyday: Bool = false, need: Need? = nil) {
        self.key = key
        self.label = label
        self.help = help
        self.control = control
        self.fallback = fallback
        self.words = words
        self.isEveryday = everyday
        self.need = need
    }

    // MARK: The value

    public func value(in defaults: UserDefaults = .standard) -> SettingValue {
        SettingValue(defaults.object(forKey: key), like: fallback) ?? fallback
    }

    public func isChanged(in defaults: UserDefaults = .standard) -> Bool { value(in: defaults) != fallback }

    /// What Lumiere comes with is stored as nothing, so a better default in a later
    /// version still reaches whoever never chose.
    public func write(_ value: SettingValue, to defaults: UserDefaults = .standard) {
        if value == fallback { defaults.removeObject(forKey: key) } else { defaults.set(value.object, forKey: key) }
    }

    /// The value as the control shows it.
    public func describe(_ value: SettingValue) -> String {
        switch control {
        case .choices(let choices):
            if let choice = choices.first(where: { $0.value == value }) { return choice.title }
        case .stepper(_, _, let unit):
            if case .whole(let figure) = value { return "\(figure) \(unit)" }
        case .slider(let range, let isReversed):
            if case .number(let figure) = value {
                let share = isReversed ? 1 - figure : (figure - range.lowerBound) / (range.upperBound - range.lowerBound)
                return "\(Int((share * 100).rounded()))%"
            }
        case .swatches:
            if case .text(let name) = value { return AccentTheme(rawValue: name)?.title ?? name }
        default: break
        }
        return value.words
    }

    public func note(for value: SettingValue) -> String? {
        guard case .choices(let choices) = control else { return nil }
        return choices.first { $0.value == value }?.note
    }
}

/// What a setting can hold.
public enum SettingValue: Hashable, Sendable, Codable {
    case flag(Bool), whole(Int), number(Double), text(String)

    /// A stored object read as the kind the setting is; nil when it is another kind.
    public init?(_ object: Any?, like kind: SettingValue) {
        switch kind {
        case .flag: guard let value = object as? Bool else { return nil }; self = .flag(value)
        case .whole: guard let value = object as? Int else { return nil }; self = .whole(value)
        case .number: guard let value = object as? Double else { return nil }; self = .number(value)
        case .text: guard let value = object as? String else { return nil }; self = .text(value)
        }
    }

    public var object: Any {
        switch self {
        case .flag(let value): value
        case .whole(let value): value
        case .number(let value): value
        case .text(let value): value
        }
    }

    public var words: String {
        switch self {
        case .flag(let on): on ? "On" : "Off"
        case .whole(let figure): String(figure)
        case .number(let figure): figure.rounded() == figure ? String(Int(figure)) : String(format: "%.2f", figure)
        case .text(let text): text.isEmpty ? "None" : text
        }
    }
}

// MARK: Short ways to write one

extension Setting {
    static func toggle(_ k: Preference.Key, _ label: String, _ help: String, words: String = "",
                       everyday: Bool = false, need: Need? = nil) -> Setting {
        Setting(k.name, label, help, .toggle, .flag(k.defaultValue), words: words, everyday: everyday, need: need)
    }
    static func choice(_ k: Preference.IntKey, _ label: String, _ help: String, _ choices: [(Int, String)],
                       words: String = "", everyday: Bool = false, need: Need? = nil) -> Setting {
        Setting(k.name, label, help, .choices(choices.map { Choice(value: .whole($0.0), title: $0.1, note: nil) }),
                .whole(k.defaultValue), words: words, everyday: everyday, need: need)
    }
    static func choice(_ k: Preference.StringKey, _ label: String, _ help: String, _ choices: [Choice],
                       words: String = "", everyday: Bool = false, need: Need? = nil) -> Setting {
        Setting(k.name, label, help, .choices(choices), .text(k.defaultValue), words: words, everyday: everyday, need: need)
    }
    static func stepper(_ k: Preference.IntKey, _ label: String, _ help: String, _ range: ClosedRange<Int>, step: Int = 1,
                        unit: String, words: String = "", everyday: Bool = false, need: Need? = nil) -> Setting {
        Setting(k.name, label, help, .stepper(range, step: step, unit: unit), .whole(k.defaultValue),
                words: words, everyday: everyday, need: need)
    }
}

extension Setting.Choice {
    static func named(_ value: String, _ title: String, _ note: String? = nil) -> Setting.Choice {
        Setting.Choice(value: .text(value), title: title, note: note)
    }
    static func figure(_ value: Double, _ title: String) -> Setting.Choice {
        Setting.Choice(value: .number(value), title: title, note: nil)
    }
}

extension Setting.Need {
    static func on(_ k: Preference.Key) -> Setting.Need { Setting.Need(key: k.name, values: [.flag(true)]) }
    static func off(_ k: Preference.Key) -> Setting.Need { Setting.Need(key: k.name, values: [.flag(false)]) }
    static func on(_ key: String) -> Setting.Need { Setting.Need(key: key, values: [.flag(true)]) }
    static func value(_ key: String, _ values: String...) -> Setting.Need {
        Setting.Need(key: key, values: values.map { .text($0) })
    }
}
