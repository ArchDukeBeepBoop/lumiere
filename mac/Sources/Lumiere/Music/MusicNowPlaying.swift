import Foundation
import MediaPlayer
import LumiereKit

/// The song playing, in Control Center, on the media keys and on headphone
/// buttons. A film has them while its player is open: see `NowPlaying`.
@MainActor
final class MusicNowPlaying {
    static let shared = MusicNowPlaying()

    private weak var music: MusicPlayerModel?
    private var pipeline: ImagePipeline?
    private var serverURL: URL?
    private var artworkFor: String?
    private var artwork: MPMediaItemArtwork?
    private var targets: [Any] = []
    private var isShowing = false

    func attach(_ music: MusicPlayerModel, pipeline: ImagePipeline?, serverURL: URL?) {
        self.music = music
        self.pipeline = pipeline
        self.serverURL = serverURL
        if targets.isEmpty { register() }
    }

    func update() {
        guard let music, !NowPlaying.shared.hasFilm else { return }
        guard let song = music.current else {
            guard isShowing else { return }
            isShowing = false
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            MPNowPlayingInfoCenter.default().playbackState = .stopped
            return
        }
        isShowing = true
        fetchArtwork(for: song)
        let masked = NowPlaying.shared.masked
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: masked ? "Lumiere" : song.item.name,
            MPMediaItemPropertyPlaybackDuration: music.duration > 0 ? music.duration : song.item.runtimeSeconds ?? 0,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: music.position,
            MPNowPlayingInfoPropertyPlaybackRate: music.isPlaying ? 1.0 : 0,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
        ]
        if !masked {
            info[MPMediaItemPropertyArtist] = song.item.artistList.joined(separator: ", ")
            info[MPMediaItemPropertyAlbumTitle] = song.item.album
            info[MPMediaItemPropertyArtwork] = artwork
        }
        let center = MPNowPlayingInfoCenter.default()
        center.nowPlayingInfo = info
        center.playbackState = music.isPlaying ? .playing : .paused
        let commands = MPRemoteCommandCenter.shared()
        commands.nextTrackCommand.isEnabled = music.canGoForward
        commands.previousTrackCommand.isEnabled = true
        // Off, or macOS draws skip buttons where next and previous belong.
        commands.skipForwardCommand.isEnabled = false
        commands.skipBackwardCommand.isEnabled = false
    }

    private func fetchArtwork(for song: LibraryEntry) {
        guard artworkFor != song.id, let pipeline, let serverURL else { return }
        artworkFor = song.id
        artwork = nil
        guard let request = ImageRequest.poster(for: song, serverURL: serverURL, width: 300, scale: 1) else { return }
        Task { [weak self] in
            guard let image = await pipeline.image(for: request), self?.artworkFor == song.id else { return }
            self?.artwork = NowPlaying.artwork(image.cgImage)
            self?.update()
        }
    }

    private func register() {
        let c = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ body: @escaping @MainActor @Sendable (MusicPlayerModel, Double?) -> Void) {
            targets.append(NowPlaying.target(command) { [weak self] position in
                guard let music = self?.music, music.hasQueue, !NowPlaying.shared.hasFilm else { return }
                body(music, position)
            })
        }
        on(c.togglePlayPauseCommand) { music, _ in music.togglePlayPause() }
        on(c.playCommand) { music, _ in if !music.isPlaying { music.resume() } }
        on(c.pauseCommand) { music, _ in if music.isPlaying { music.pause() } }
        on(c.nextTrackCommand) { music, _ in music.next() }
        on(c.previousTrackCommand) { music, _ in music.previous() }
        on(c.changePlaybackPositionCommand) { music, position in if let position { music.seek(to: position) } }
    }
}
