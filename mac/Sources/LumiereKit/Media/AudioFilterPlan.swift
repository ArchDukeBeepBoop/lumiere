import Foundation

/// The mpv commands that take the audio filters from what is on to what is
/// wanted: remove only what is on and no longer wanted, add only what is wanted
/// and not yet on.
///
/// Every play used to remove both filters first, on or not, and mpv answered
/// each with "item label @… not found" — fifty-six warnings over a few days,
/// drowning the log lines that diagnose real playback problems.
public enum AudioFilterPlan {
    public static let dialogue = "@dialogue"
    public static let quieter = "@quieter"

    static let definitions = [
        dialogue: "@dialogue:lavfi=[highpass=f=100,equalizer=f=2200:t=q:w=1.2:g=5]",
        quieter: "@quieter:lavfi=[acompressor=threshold=0.1:ratio=4:attack=20:release=250:makeup=3]",
    ]

    /// The wanted set of labels for the two switches.
    public static func wanted(enhanceDialogue: Bool, reduceLoud: Bool) -> Set<String> {
        var labels: Set<String> = []
        if enhanceDialogue { labels.insert(dialogue) }
        if reduceLoud { labels.insert(quieter) }
        return labels
    }

    /// Commands, removals first, in a fixed order so the same change always
    /// sends the same commands.
    public static func commands(active: Set<String>, wanted: Set<String>) -> [[String]] {
        let order = [dialogue, quieter]
        let removals = order.filter { active.contains($0) && !wanted.contains($0) }
            .map { ["af", "remove", $0] }
        let additions = order.filter { wanted.contains($0) && !active.contains($0) }
            .compactMap { definitions[$0].map { ["af", "add", $0] } }
        return removals + additions
    }
}
