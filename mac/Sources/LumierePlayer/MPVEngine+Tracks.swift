import Foundation
import CMPV
import LumiereKit

/// The track list, read from mpv. Split from MPVBridge.swift for the 300-line rule.
extension MPVEngine {
    // MARK: - Track list

    /// Reads mpv's track list into the engine-neutral `MediaTrack` shape.
    ///
    /// Track ids here are mpv's own (`aid`/`sid`), not array indices — selecting
    /// by position would pick the wrong stream on any file whose tracks are not
    /// numbered consecutively, which is most remuxes.
    func reloadTracks() async {
        guard let count = await intProperty("track-list/count"), count > 0 else {
            cachedAudioTracks = []
            cachedSubtitleTracks = []
            return
        }

        var audio: [MediaTrack] = []
        var subtitles: [MediaTrack] = []

        for index in 0..<Int(count) {
            let type = await stringProperty("track-list/\(index)/type") ?? ""
            guard type == "audio" || type == "sub" else { continue }

            let id = Int(await stringProperty("track-list/\(index)/id") ?? "") ?? index
            let language = await stringProperty("track-list/\(index)/lang")
            let codec = await stringProperty("track-list/\(index)/codec")
            let title = await stringProperty("track-list/\(index)/title")
            let channels = Int(await stringProperty("track-list/\(index)/demux-channel-count") ?? "")
            let isDefault = await stringProperty("track-list/\(index)/default") == "yes"
            let isForced = await stringProperty("track-list/\(index)/forced") == "yes"
            let isSelected = await stringProperty("track-list/\(index)/selected") == "yes"

            let track = MediaTrack(
                id: id,
                title: displayTitle(
                    title: title, language: language, codec: codec,
                    channels: channels, type: type, id: id
                ),
                language: language,
                codec: codec.map { MediaSummary.normalise(codec: $0) },
                channels: channels,
                isDefault: isDefault,
                isForced: isForced,
                isSelected: isSelected
            )

            if type == "audio" { audio.append(track) } else { subtitles.append(track) }
        }

        cachedAudioTracks = audio
        cachedSubtitleTracks = subtitles
    }

    private func displayTitle(
        title: String?, language: String?, codec: String?,
        channels: Int?, type: String, id: Int
    ) -> String {
        if let title, !title.isEmpty { return title }

        var parts: [String] = []
        if let language, !language.isEmpty { parts.append(language.uppercased()) }
        if let codec, !codec.isEmpty { parts.append(MediaSummary.normalise(codec: codec)) }
        if type == "audio", let channels {
            switch channels {
            case 8: parts.append("7.1")
            case 6: parts.append("5.1")
            case 2: parts.append("Stereo")
            case 1: parts.append("Mono")
            default: break
            }
        }
        return parts.isEmpty ? "Track \(id)" : parts.joined(separator: " · ")
    }
}
