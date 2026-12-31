import Foundation

/// Settings of a test's own, empty each time. A suite named by a path keeps its file there, in
/// the temporary folder; a plain name keeps one in ~/Library/Preferences, and tests that named
/// theirs afresh had left 1,022 of them (2026-12-27).
public func scratchDefaults() -> UserDefaults {
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-test-settings", isDirectory: true)
    try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    return UserDefaults(suiteName: folder.appendingPathComponent(UUID().uuidString).path)!
}
