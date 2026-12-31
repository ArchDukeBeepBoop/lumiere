import Foundation
import TestKit

/// Nothing declared and never used.
///
/// The 2026-12-09 audit found 25 functions, 7 properties and a type nobody
/// called — theme tokens of designs since replaced, client calls for screens
/// since rebuilt — each still read, kept compiling and trusted as if live.
@MainActor
func registerDeadCodeTests(_ t: TestRunner) {
    t.suite("No dead code") { t in
        t.test("regression: every function is called somewhere") {
            let root = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            var counts: [Substring: Int] = [:]
            var declared: [(String, String)] = []
            let declaration = try! NSRegularExpression(
                pattern: #"^\s*(?:@\w+\s+)*(?:(?:public|private|fileprivate|internal|static|nonisolated|mutating|final|class)\s+)*func\s+([A-Za-z_]\w*)"#,
                options: .anchorsMatchLines)
            for folder in ["Sources", "Tests"] {
                let base = root.appendingPathComponent(folder)
                let files = FileManager.default.enumerator(at: base, includingPropertiesForKeys: nil)?
                    .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" } ?? []
                for file in files {
                    guard let text = try? String(contentsOf: file, encoding: .utf8) else { continue }
                    for word in text.split(whereSeparator: { !($0.isLetter || $0.isNumber || $0 == "_") }) {
                        counts[word, default: 0] += 1
                    }
                    guard folder == "Sources" else { continue }
                    let range = NSRange(text.startIndex..., in: text)
                    for match in declaration.matches(in: text, range: range) {
                        if let name = Range(match.range(at: 1), in: text) {
                            declared.append((String(text[name]), file.lastPathComponent))
                        }
                    }
                }
            }
            // Called by AppKit or SwiftUI, never by name here.
            let byTheSystem: Set<String> = ["applicationDockMenu", "applicationWillTerminate", "applicationWillFinishLaunching",
                                             "placeSubviews", "makeBody"]  // SwiftUI Layout, and its styles
            let unused = declared.filter { !byTheSystem.contains($0.0) && counts[Substring($0.0), default: 0] < 2 }
            t.expect(unused.isEmpty, "declared and never used: \(unused.map { "\($0.0) (\($0.1))" })")
        }
    }
}
