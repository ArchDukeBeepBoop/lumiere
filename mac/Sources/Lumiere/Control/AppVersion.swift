import Foundation
import LumiereKit

/// The version a person is shown: Lumiere's own, with the day it was built.
///
/// Never the server's "Version" field. That one is the Jellyfin it speaks like, there for
/// other apps to read, and it has said the same number since the first day.
enum AppVersion {
    static var text: String { text(Bundle.main.infoDictionary ?? [:]) }

    static func text(_ info: [String: Any]) -> String {
        let version = "Lumiere \(info["CFBundleShortVersionString"] as? String ?? "(development copy)")"
        guard let built = info["LumiereBuilt"] as? String,
              let day = try? Date(built, strategy: .iso8601.year().month().day()) else { return version }
        var style = Date.FormatStyle(date: .long, time: .omitted)
        style.timeZone = .gmt
        return "\(version), built \(day.formatted(style))"
    }

    /// The build now answering is not the one this app carries: an update the server has not taken up.
    static func serverIsOlder() async -> Bool {
        guard let carried = Bundle.main.infoDictionary?["LumiereServerBuild"] as? String,
              let url = URL(string: "http://127.0.0.1:8098/System/Info/Public"),
              let (data, _) = try? await QuietSession.shared.data(from: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let running = json["LumiereBuild"] as? String else { return false }
        return running != carried
    }
}
