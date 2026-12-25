import Foundation

/// What is inside a video or sound file, as ffprobe tells it.
public struct FileLook: Equatable, Sendable {
    public var seconds: Double = 0
    public var width = 0
    public var height = 0
    public var isHDR = false
    public var video: String?
    public var audio: [String] = []
    public var subtitles: [String] = []

    /// "4K HDR", "1080p". By width as well, so a wide film cropped to 1600
    /// lines is still 4K.
    public var quality: String? {
        guard height > 0 else { return nil }
        let size: String
        if width >= 3200 || height >= 1800 { size = "4K" }
        else if width >= 1800 || height >= 1000 { size = "1080p" }
        else if width >= 1200 || height >= 700 { size = "720p" }
        else { size = "\(height)p" }
        return isHDR ? size + " HDR" : size
    }

    public init() {}

    /// Nil for an answer that is not one, never a file with nothing in it.
    public init?(probe: Data) {
        struct Answer: Decodable {
            struct Stream: Decodable {
                var codec_type: String?, codec_name: String?, color_transfer: String?
                var width: Int?, height: Int?
                var tags: [String: String]?
                var disposition: [String: Int]?
            }
            struct Format: Decodable { var duration: String? }
            var streams: [Stream]?
            var format: Format?
        }
        guard let answer = try? JSONDecoder().decode(Answer.self, from: probe),
              let streams = answer.streams, !streams.isEmpty else { return nil }
        seconds = answer.format?.duration.flatMap(Double.init) ?? 0
        for stream in streams {
            let language = Self.language(stream.tags)
            switch stream.codec_type {
            case "video" where stream.disposition?["attached_pic"] != 1 && video == nil:
                video = stream.codec_name
                width = stream.width ?? 0
                height = stream.height ?? 0
                isHDR = ["smpte2084", "arib-std-b67"].contains(stream.color_transfer ?? "")
            case "audio": audio.append(language ?? "Unknown")
            case "subtitle": subtitles.append(language ?? "Unknown")
            default: break
            }
        }
        audio = Self.once(audio)
        subtitles = Self.once(subtitles)
    }

    private static func language(_ tags: [String: String]?) -> String? {
        guard let raw = tags?.first(where: { $0.key.lowercased() == "language" })?.value,
              !raw.isEmpty, raw != "und" else { return nil }
        return Locale.current.localizedString(forLanguageCode: LanguageCode.canonical(raw)) ?? raw
    }

    private static func once(_ names: [String]) -> [String] {
        var seen = Set<String>()
        return names.filter { seen.insert($0).inserted }
    }

    /// Where the pictures of a file are taken: spread through it, off the
    /// opening logos and the credits.
    public static func stillTimes(seconds: Double, count: Int = 6) -> [Double] {
        guard seconds > 0, count > 0 else { return [] }
        return (0..<count).map { seconds * (0.08 + 0.8 * Double($0) / Double(max(count - 1, 1))) }
    }
}
