import Foundation
import Observation
import LumiereKit

/// Credits by role. Split from DetailModel.swift for the 300-line rule.
extension DetailModel {
    func people(type: String) -> [String] {
        (detail?.people ?? [])
            .filter { $0.type == type }
            .compactMap(\.name)
    }

    var bitrateText: String? {
        guard let bitrate = selectedSource?.bitrate, bitrate > 0 else { return nil }
        return String(format: "%.1f Mbps", Double(bitrate) / 1_000_000)
    }
}
