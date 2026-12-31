import Foundation

/// What a video file lacks, as the server found it by reading a few places in it.
public enum IncompleteVideo {
    /// The words for the server's answer; nil for a whole file, or one not looked at yet.
    /// A word this app does not know still means that something is missing.
    public static func note(_ missing: String?) -> String? {
        switch missing {
        case nil, "": return nil
        case "empty": return "This file is empty. Its download never finished."
        case "holes": return "Parts of this file are missing. It may stop or skip."
        case "cut": return "This file is cut short. The end is missing."
        default: return "This file is not complete."
        }
    }
}

extension ItemRecord {
    public var incompleteNote: String? { IncompleteVideo.note(missing) }
}
