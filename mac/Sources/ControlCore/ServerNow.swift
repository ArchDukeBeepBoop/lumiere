import Foundation

/// What the server is doing, as it leaves it for the menu in `~/Library/Preferences`
/// (LumiereServer `background.KeepNow`). Which devices watch, never what they watch.
public struct ServerNow: Decodable, Equatable, Sendable {
    public struct Viewer: Decodable, Equatable, Sendable, Identifiable {
        public let device: String
        public let since: Date
        public var id: String { device + "\(since.timeIntervalSince1970)" }
        enum CodingKeys: String, CodingKey { case device = "Device", since = "Since" }
        public init(device: String, since: Date) { (self.device, self.since) = (device, since) }
    }

    public let watching: [Viewer]
    /// In the server's words, such as "Looking for new files".
    public let working: [String]
    enum CodingKeys: String, CodingKey { case watching = "Watching", working = "Working" }
    public init(watching: [Viewer], working: [String]) { (self.watching, self.working) = (watching, working) }

    /// "Living Room is watching", or nil when nobody is.
    public var whoWatches: String? {
        switch watching.count {
        case 0: nil
        case 1: "\(watching[0].device) is watching"
        case 2: "\(watching[0].device) and \(watching[1].device) are watching"
        default: "\(watching.count) devices are watching"
        }
    }

    /// The line on the server's own work. Films and pauses hold it.
    public func work(pausedUntil: Date?, locale: Locale = .current, zone: TimeZone = .current) -> String {
        if let pausedUntil {
            var style = Date.FormatStyle(date: .omitted, time: .shortened, locale: locale)
            style.timeZone = zone
            return "Paused until \(pausedUntil.formatted(style))"
        }
        guard let first = working.first else { return "Nothing to do" }
        if !watching.isEmpty { return "Waiting for the film to end" }
        return working.count == 1 ? first : "\(first), and \(working.count - 1) more"
    }
}

public extension ServerFiles {
    static let nowName = "com.lumiere.server.now.json"
    static let pauseName = "com.lumiere.server.pause.json"
    /// The server listens to no longer pause than this.
    static let longestPause: TimeInterval = 24 * 3600

    /// Nil when the server has not said: one from before it did, or one that is off.
    static func now(in dir: URL = preferences) -> ServerNow? {
        guard let data = try? Data(contentsOf: dir.appendingPathComponent(nowName)) else { return nil }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try? decoder.decode(ServerNow.self, from: data)
    }

    static func pausedUntil(in dir: URL = preferences, now: Date = Date()) -> Date? {
        guard let data = try? Data(contentsOf: dir.appendingPathComponent(pauseName)),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: String],
              let until = object["Until"].flatMap({ ISO8601DateFormatter().date(from: $0) }),
              until > now, until.timeIntervalSince(now) <= longestPause + 60 else { return nil }
        return until
    }

    /// Holds the server's own work until then. Nil lets it go on.
    static func pause(until: Date?, in dir: URL = preferences) throws {
        let file = dir.appendingPathComponent(pauseName)
        guard let until else {
            if FileManager.default.fileExists(atPath: file.path) { try FileManager.default.removeItem(at: file) }
            return
        }
        let data = try JSONSerialization.data(withJSONObject: ["Until": ISO8601DateFormatter().string(from: until)])
        try data.write(to: file, options: .atomic)
    }

    /// Eight in the morning, the next one there is.
    static func tomorrowMorning(after now: Date = Date(), calendar: Calendar = .current) -> Date {
        calendar.nextDate(after: now, matching: DateComponents(hour: 8), matchingPolicy: .nextTime) ?? now.addingTimeInterval(8 * 3600)
    }
}
