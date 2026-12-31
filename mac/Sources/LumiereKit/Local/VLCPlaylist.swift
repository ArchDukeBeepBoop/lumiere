import Foundation

/// A VLC playlist read from disk: `.xspf` (VLC's own), `.m3u` / `.m3u8` and
/// `.pls`. Pure: text in, file locations out — matching them to the library is
/// the server's (`JellyfinClient.importPlaylist`).
public enum VLCPlaylist {
    public struct Parsed: Equatable, Sendable {
        public let title: String?
        public let files: [URL]
    }

    public static let extensions: Set<String> = ["xspf", "m3u", "m3u8", "pls"]

    /// A playlist file on this Mac, rather than an HLS stream address.
    public static func isImportable(_ url: URL) -> Bool {
        url.isFileURL && extensions.contains(url.pathExtension.lowercased())
    }

    public static func parse(_ data: Data, fileURL: URL) -> Parsed {
        let base = fileURL.deletingLastPathComponent()
        let fallback = fileURL.deletingPathExtension().lastPathComponent
        switch fileURL.pathExtension.lowercased() {
        case "xspf":
            let reader = XSPFReader()
            let parser = XMLParser(data: data)
            parser.delegate = reader
            parser.parse()
            return Parsed(title: reader.title ?? fallback,
                          files: reader.locations.compactMap { file($0, base: base) })
        case "pls":
            let lines = text(data).components(separatedBy: .newlines)
            let files = lines.compactMap { line -> URL? in
                let parts = line.split(separator: "=", maxSplits: 1).map(String.init)
                guard parts.count == 2, parts[0].lowercased().hasPrefix("file") else { return nil }
                return file(parts[1], base: base)
            }
            return Parsed(title: fallback, files: files)
        default:
            var title: String?
            var files: [URL] = []
            for raw in text(data).components(separatedBy: .newlines) {
                let line = raw.trimmingCharacters(in: .whitespaces)
                if line.uppercased().hasPrefix("#PLAYLIST:") {
                    title = String(line.dropFirst("#PLAYLIST:".count)).trimmingCharacters(in: .whitespaces)
                } else if !line.isEmpty, !line.hasPrefix("#"), let url = file(line, base: base) {
                    files.append(url)
                }
            }
            return Parsed(title: title.flatMap { $0.isEmpty ? nil : $0 } ?? fallback, files: files)
        }
    }

    /// The paths one file might be stored under. macOS hands out names
    /// decomposed (é as e + accent) and VLC may write either form, so both go,
    /// and the server matches whichever it holds.
    public static func pathCandidates(_ url: URL) -> [String] {
        let path = url.standardizedFileURL.path
        var out: [String] = []
        for form in [path, path.precomposedStringWithCanonicalMapping, path.decomposedStringWithCanonicalMapping]
            where !out.contains(form) {
            out.append(form)
        }
        return out
    }

    /// A playlist line as a local file, or nil for a stream address: a
    /// `file://` URL, an absolute path, or a path relative to the playlist.
    static func file(_ raw: String, base: URL) -> URL? {
        let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if line.isEmpty { return nil }
        if line.hasPrefix("/") { return URL(fileURLWithPath: line, isDirectory: false) }
        if let url = URL(string: line), let scheme = url.scheme {
            return scheme == "file" ? url : nil
        }
        if line.hasPrefix("~") {
            return URL(fileURLWithPath: (line as NSString).expandingTildeInPath, isDirectory: false)
        }
        return URL(fileURLWithPath: line, isDirectory: false, relativeTo: base).absoluteURL
    }

    private static func text(_ data: Data) -> String {
        String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
    }
}

/// The parts of an XSPF document a playlist needs: its title and each
/// track's location. Used by one parse on one thread, then discarded.
private final class XSPFReader: NSObject, XMLParserDelegate {
    var title: String?
    var locations: [String] = []
    private var text = ""
    private var depthInTrack = 0

    func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?,
                qualifiedName: String?, attributes: [String: String] = [:]) {
        if name == "track" { depthInTrack += 1 }
        text = ""
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) { text += string }

    func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
        let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        switch name {
        case "track": depthInTrack -= 1
        case "location" where depthInTrack > 0 && !value.isEmpty: locations.append(value)
        case "title" where depthInTrack == 0 && title == nil && !value.isEmpty: title = value
        default: break
        }
        text = ""
    }
}
