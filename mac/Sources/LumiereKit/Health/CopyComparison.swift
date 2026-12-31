import Foundation

/// What tells one file from another of the same thing, as the server read it.
public struct CopyDetails: Decodable, Sendable, Equatable {
    public struct Track: Decodable, Sendable, Equatable {
        public let language: String
        public let channels: Int
        enum CodingKeys: String, CodingKey { case language = "Language", channels = "Channels" }
    }

    public let folder: String
    public let file: String
    public let size: Int64
    public let seconds: Int
    public let height: Int
    public let codec: String
    public let range: String
    public let bitRate: Int64
    public let audio: [Track]
    public let subtitles: [String]
    public let added: String

    enum CodingKeys: String, CodingKey {
        case folder = "Folder", file = "File", size = "Size", seconds = "Seconds", height = "Height", codec = "Codec"
        case range = "Range", bitRate = "BitRate", audio = "Audio", subtitles = "Subtitles", added = "Added"
    }
}

/// Copies side by side: one row a fact, and which of them differ.
public enum CopyComparison {
    public struct Row: Sendable, Equatable, Identifiable {
        public let title: String
        /// One for each copy, in the order given.
        public let values: [String]
        public var id: String { title }
        /// What is the same for all of them decides nothing.
        public var differs: Bool { Set(values).count > 1 }
    }

    /// - Parameter watched: by id. A copy this Mac has not read yet is left out, and shows a dash.
    public static func rows(_ parts: [LibraryHealthIssue.Part], watched: [String: Bool], locale: Locale = .current) -> [Row] {
        let files = parts.map(\.file)
        guard files.allSatisfy({ $0 != nil }) else { return [] }
        func row(_ title: String, _ value: (CopyDetails) -> String) -> Row {
            Row(title: title, values: files.map { file in
                let text = file.map(value) ?? ""
                return text.isEmpty ? "—" : text
            })
        }
        return [
            row("Picture") { picture($0) },
            row("Size") { ByteCountFormatter.string(fromByteCount: $0.size, countStyle: .file) },
            row("Quality") { $0.bitRate > 0 ? "\((Double($0.bitRate) / 1e6).formatted(.number.precision(.fractionLength(1)).locale(locale))) Mbps" : "" },
            row("Length") { Duration.seconds($0.seconds).formatted(.time(pattern: .hourMinuteSecond)) },
            row("Sound") { file in
                file.audio.map { "\(language($0.language, locale)) \(layout($0.channels))".trimmingCharacters(in: .whitespaces) }
                    .joined(separator: "\n")
            },
            row("Subtitles") { file in
                file.subtitles.isEmpty ? "None" : file.subtitles.map { language($0, locale) }.joined(separator: ", ")
            },
            Row(title: "Watched", values: parts.map { part in watched[part.id].map { $0 ? "Yes" : "No" } ?? "—" }),
            row("Added") { String($0.added.prefix(10)) },
            row("Folder") { ($0.folder as NSString).lastPathComponent },
            row("File") { $0.file },
        ]
    }

    private static func picture(_ file: CopyDetails) -> String {
        let codec = ["hevc": "HEVC", "h265": "HEVC", "h264": "H.264", "avc": "H.264", "av1": "AV1"][file.codec] ?? file.codec
        return [file.height > 0 ? "\(file.height)p" : "", codec, file.range == "SDR" ? "" : file.range]
            .filter { !$0.isEmpty }.joined(separator: " ")
    }

    private static func language(_ code: String, _ locale: Locale) -> String {
        guard !code.isEmpty, code != "und" else { return "Unnamed" }
        return locale.localizedString(forLanguageCode: code) ?? code
    }

    private static func layout(_ channels: Int) -> String {
        switch channels {
        case 0: ""
        case 1: "mono"
        case 2: "stereo"
        case 6: "5.1"
        case 8: "7.1"
        default: "\(channels) channels"
        }
    }

    // MARK: Keeping one

    /// One finding settled: this copy stays, those go.
    public struct Choice: Sendable, Equatable {
        /// The finding it settles.
        public let finding: String
        public let kept: LibraryHealthIssue.Part
        public let gone: [LibraryHealthIssue.Part]

        public init?(keeping kept: LibraryHealthIssue.Part, of sample: LibraryHealthIssue.Sample) {
            let gone = (sample.parts ?? []).filter { $0.id != kept.id }
            guard !gone.isEmpty, gone.count + 1 == sample.parts?.count else { return nil }
            (self.finding, self.kept, self.gone) = (sample.id, kept, gone)
        }
    }

    /// The other findings with a copy in each of the same folders: the rest of a season in the
    /// same two releases. The copy kept is the one in the same folder. Where two copies share a
    /// folder, nothing says which release either belongs to, so there are none.
    public static func alike(_ choice: Choice, in samples: [LibraryHealthIssue.Sample]) -> [Choice] {
        let folders = ([choice.kept] + choice.gone).compactMap { $0.file?.folder }
        guard let keeps = choice.kept.file?.folder, Set(folders).count == choice.gone.count + 1 else { return [] }
        return samples.compactMap { sample in
            let parts = sample.parts ?? []
            guard parts.count == folders.count, !parts.contains(where: { $0.id == choice.kept.id }),
                  Set(parts.compactMap { $0.file?.folder }) == Set(folders),
                  let kept = parts.first(where: { $0.file?.folder == keeps }) else { return nil }
            return Choice(keeping: kept, of: sample)
        }
    }

    public static func size(_ choices: [Choice]) -> Int64 {
        choices.flatMap(\.gone).reduce(0) { $0 + ($1.file?.size ?? 0) }
    }
}
