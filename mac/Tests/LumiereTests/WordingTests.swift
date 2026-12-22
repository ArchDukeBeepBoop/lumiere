import Foundation
import TestKit

/// Phase 4 of IDENTITY.md, the wording pass (2026-12-20): captions say what a
/// control does in a sentence or two, from the user's side of the screen.
@MainActor
func registerWordingTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    let app = root.appendingPathComponent("Sources/Lumiere")
    // Every on-screen sentence: a Text/caption/SettingsNote/help literal,
    // concatenations joined.
    func sentences() -> [(String, String)] {
        let call = try! NSRegularExpression(
            pattern: #"(Text|caption|SettingsNote|help)\(\s*((?:"(?:[^"\\]|\\.)*"\s*(?:\+\s*)?)+)"#)
        let literal = try! NSRegularExpression(pattern: #""((?:[^"\\]|\\.)*)""#)
        var found: [(String, String)] = []
        let files = FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil)?
            .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" } ?? []
        for file in files {
            guard let text = try? String(contentsOf: file, encoding: .utf8) else { continue }
            let ns = text as NSString
            for match in call.matches(in: text, range: NSRange(location: 0, length: ns.length)) {
                let group = ns.substring(with: match.range(at: 2)) as NSString
                let joined = literal.matches(in: group as String, range: NSRange(location: 0, length: group.length))
                    .map { group.substring(with: $0.range(at: 1)) }.joined()
                found.append((file.lastPathComponent, joined))
            }
        }
        return found
    }
    t.suite("Wording") { t in
        let all = sentences()
        t.test("the scan finds the app's sentences") { t.expect(all.count > 300, "\(all.count)") }
        // regression: Settings captions averaged 170 characters, the longest 434,
        // explaining the implementation instead of the choice (2026-12-20).
        t.test("regression: no caption runs past 200 characters") {
            for (file, sentence) in all where sentence.count > 200 {
                t.expect(false, "\(file): \(sentence.prefix(80))… (\(sentence.count))")
            }
        }
        t.test("regression: no sentence offers the scrubbing previews that were removed") {
            for (file, sentence) in all where sentence.lowercased().contains("scrubbing preview") {
                t.expect(false, "\(file): \(sentence.prefix(80))")
            }
        }
        t.test("no apologies, no vague failures") {
            for (file, sentence) in all {
                let lower = sentence.lowercased()
                for phrase in ["oops", "sorry", "something went wrong", "unfortunately"] where lower.contains(phrase) {
                    t.expect(false, "\(file): \(phrase)")
                }
            }
        }
    }
}
