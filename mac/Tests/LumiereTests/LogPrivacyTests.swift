import Foundation
import LumiereKit
import TestKit

/// The text up to the parenthesis that closes the one before it.
private func untilClosed(_ text: String) -> String {
    var depth = 1
    for index in text.indices {
        if text[index] == "(" { depth += 1 } else if text[index] == ")" { depth -= 1 }
        if depth == 0 { return String(text[..<index]).trimmingCharacters(in: .whitespacesAndNewlines) }
    }
    return text
}

@MainActor
func registerLogPrivacyTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The app's log never names a private library") { t in
        // regression: "[sync] starting <name>" and "[home] after <name>" named the
        // private libraries in lumiere.log on every sync (2026-12-14).
        t.test("regression: a hidden name is replaced, longest first; others stay readable") {
            let line = Diagnostics.redacted("[sync] starting Room Shelf Extra, then Films",
                                            hiding: ["Room Shelf", "Room Shelf Extra"])
            t.expectEqual(line, "[sync] starting \(Diagnostics.hiddenName), then Films")
        }
        // regression: an error carries the address asked for, words searched for included, and
        // the place of the file it is about; ten lines named a collection or a file themselves
        // (2026-12-27).
        t.test("regression: an error's address keeps only its server, and a file's name and place go") {
            func kept(_ line: String) -> String { Diagnostics.redacted(line, hiding: []) }
            t.expectEqual(kept("[search] failed: NSErrorFailingURLKey=http://10.0.0.2:8096/Items?searchTerm=Quiet%20Title, code -1004"),
                          "[search] failed: NSErrorFailingURLKey=http://10.0.0.2:8096/…, code -1004")
            t.expectEqual(kept("[http] https://user:secret@host.local/x?token=abc"), "[http] https://host.local/…")
            t.expectEqual(kept("[x] The file “Quiet Title.mkv” couldn’t be opened"), "[x] The file (a name) couldn’t be opened")
            t.expectEqual(kept("[mpv/error] Cannot open file '/Volumes/M/Quiet Title/01.mkv': No such file"),
                          "[mpv/error] Cannot open file (a file): No such file")
            t.expectEqual(kept("[x] code 260, NSFilePath=/Volumes/M/Quiet Title/01 (a), b.mkv"), "[x] code 260, NSFilePath=(a file)")
            t.expectEqual(kept("[x] file:///Users/x/Quiet%20Title.mkv gone"), "[x] (a file) gone")
            for plain in ["[http] GET /Items/abc/Images -> 404 (from f())", "[home] cards 0.4s / shelves 0.2s", "[sync] finished Films — 3/4 seen"] {
                t.expectEqual(kept(plain), plain)
            }
        }
        t.test("regression: no line names a title, a file or a search") {
            /// What may be put into a line though it reads like a name.
            let fine: Set<String> = [
                "library.name", "report.lastPathComponent", "menu.title", "url.host ?? \"playlist\"", "routed.serverURL.host ?? \"?\"",
                "request.url?.path ?? \"?\"", "ConnectionState.message(for: error)", "DeviceIdentity.deviceName.debugDescription",
                "selectedSubtitleTrack.map(String.init) ?? \"off\"", "snapshot.subtitleTracks.count", "request.linkedFiles.count", "profileName",
                "path", "name", "name ?? \"?\"", "text", "message", "message.trimmingCharacters(in: .newlines)", "errorText(status)", // mpv's own
            ]
            let reads = try! Regex("(?i)name|title|path|file|url|term|query|text|message")
            let base = root.appendingPathComponent("Sources")
            let swift = (FileManager.default.enumerator(at: base, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? [])
                .filter { $0.pathExtension == "swift" }
            var lines = 0
            for file in swift {
                let text = (try? String(contentsOf: file, encoding: .utf8)) ?? ""
                for call in text.components(separatedBy: "Diagnostics.log(").dropFirst() {
                    lines += 1
                    let line = untilClosed(call)
                    // An option's value can be a film's address, or a title given to mpv.
                    t.expect(!line.contains("=\\(value)") && !line.contains("\\(parts[1])"), "\(file.lastPathComponent): an option with its value")
                    for value in line.components(separatedBy: "\\(").dropFirst().map(untilClosed) where value.contains(reads) {
                        t.expect(fine.contains(value) || value.hasSuffix("components.seconds)") || value.contains("cost.components"),
                                 "\(file.lastPathComponent): \(value)")
                    }
                }
            }
            t.expect(lines > 100, "only \(lines) lines found: the search is broken")
        }
        t.test("every line goes through it, and the app keeps the names current") {
            t.expect(source("Sources/LumiereKit/Media/Diagnostics.swift")
                .contains("let message = redacted(message, hiding: hidden.withLock { $0 })"))
            t.expect(source("Sources/Lumiere/AppModel.swift")
                .contains("var libraries: [LibraryRecord] = [] { didSet { hidePrivateNamesInLog() } }"))
            t.expect(source("Sources/Lumiere/AppModel+Privacy.swift").contains("func applyPrivacy() async {\n        hidePrivateNamesInLog()"))
        }
    }
}
