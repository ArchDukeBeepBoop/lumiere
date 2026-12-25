import Foundation
import AppKit
import CMPV
import LumiereKit

/// Creating the mpv handle: every option this engine sets, and why. Split from
/// MPVEngine.swift for the 300-line rule — the options are most of what the
/// engine knows, and each carries the measurement that chose it.
@MainActor
extension MPVEngine {

    func createHandle(for request: PlaybackRequest) throws {
        guard let handle = mpv_create() else {
            throw PlayerEngineError.engineUnavailable("mpv_create returned null.")
        }
        self.handle = handle

        // Metal: mpv draws into the host view itself (see `MPVHostView`).
        // OpenGL: the host owns the surface and mpv renders into it on demand.
        for (key, value) in MPVVideoOutput.options(metal: view.usesMetal, windowID: view.windowID) {
            setOption(key, value)
        }

        // Hardware decoding, zero-copy if this embedding can take it and
        // copy-back when it cannot — which, through the OpenGL render API, it
        // cannot. Asking for zero-copy alone left every file decoded in
        // software. See `HardwareDecode`.
        setOption("hwdec", HardwareDecode.preferred)
        // Only where this Mac has the hardware. See `hardwareDecodeCodecs`.
        setOption("hwdec-codecs", SystemCapabilities.detect().hardwareDecodeCodecs)

        // No direct rendering: it deadlocks. A software decoder then takes its frame
        // buffers from the thread that renders, while a synchronous libmpv call on that
        // thread waits for the core, and the core waits for the decoder. libmpv's docs
        // warn of this under "Threading". The cost is one copy per frame.
        setOption("vd-lavc-dr", "no")

        // The seekable cache lets a scrub back over ground already read come
        // from memory rather than another range request.
        //
        // `cache-pause` is left at mpv's default, on. It was turned off here
        // for a build, on the theory that a loopback server refills a cache
        // faster than a pause is worth — but the library sits on a USB disk
        // that answers a read in ten to fifty milliseconds, and when it fell
        // behind the picture played on through the gap instead of pausing to
        // refill: the "videos look choppy" report. A brief buffering pause is
        // the honest behaviour on a slow disk.
        setOption("demuxer-seekable-cache", "yes")

        // Nothing of mpv's own UI: Lumiere draws the controls.
        setOption("osc", "no")
        setOption("osd-level", "0")
        setOption("input-default-bindings", "no")
        setOption("input-vo-keyboard", "no")
        setOption("terminal", "no")
        // Never read the user's ~/.config/mpv — their settings must not silently
        // change how this app behaves.
        setOption("config", "no")
        setOption("load-scripts", "no")
        setOption("ytdl", "no")

        // LUMIERE_MPV_OPTIONS="vd-lavc-dr=yes,opengl-pbo=yes" overrides anything
        // above, for measuring one option against another without a rebuild.
        // Applied last so it wins; never read from the user's config.
        if let extra = ProcessInfo.processInfo.environment["LUMIERE_MPV_OPTIONS"] {
            for pair in extra.split(separator: ",") {
                let parts = pair.split(separator: "=", maxSplits: 1).map(String.init)
                guard parts.count == 2 else { continue }
                Diagnostics.log("[mpv] option override \(parts[0])=\(parts[1])")
                setOption(parts[0], parts[1])
            }
        }

        // Subtitle styling. The fonts live in the bundle rather than being assumed
        // present, and this points libass at that directory — without it a chosen
        // family silently resolves to a default and the setting appears to do
        // nothing at all.
        // One directory holding both the bundled faces and anything the user has
        // added — mpv takes a single path, and `seed` is what keeps that path
        // complete. Without it, adding one font would make the three presets stop
        // resolving.
        SubtitleFonts.seed()
        setOption("sub-fonts-dir", SubtitleFonts.directory.path)
        for (key, value) in SubtitleStyle.style(
            id: UserDefaults.standard.string(forKey: "subtitleStyle")
        ).mpvOptions {
            setOption(key, value)
        }
        // After the style, so its `sub-ass-override` wins where a size is set. The
        // preset asks libass to leave ASS alone; a chosen size asks it to apply the
        // scale and nothing else, and the later option is the one that takes.
        // A face the user picked outright, overriding the preset's. Last, so it
        // beats the `sub-font` the style just set.
        let family = UserDefaults.standard.string(forKey: "subtitleFontFamily") ?? ""
        if !family.isEmpty { setOption("sub-font", family) }

        for (key, value) in SubtitleSize.size(
            id: UserDefaults.standard.string(forKey: "subtitleSize")
        ).mpvOptions {
            setOption(key, value)
        }

        // Keep the file open at EOF so the end can be reported rather than mpv
        // idling out from under us.
        setOption("keep-open", "yes")
        setOption("idle", "yes")

        // Colour handling. target-colorspace-hint lets libplacebo drive the
        // display's colour space where the OS allows it; tone mapping only
        // applies when the source is brighter than the target, so setting it
        // unconditionally is safe for SDR content.
        setOption("target-colorspace-hint", "yes")
        setOption("tone-mapping", "bt.2390")
        if request.toneMapDolbyVision {
            // Profile 5 carries no HDR10 fallback layer, so without libplacebo
            // applying the RPU the picture comes out green and washed.
            setOption("target-trc", "pq")
        }

        // Cache sizing is the single biggest lever on playback footprint, and the
        // defaults are wrong for this app in both directions.
        //
        // `cache=yes` forces the demuxer cache on for local files too, where the
        // OS page cache already does the job — that alone put sustained 4K
        // playback at ~700 MB against a 400 MB budget. `auto` keeps the cache for
        // network streams, which is every Jellyfin direct-play URL, and drops it
        // for local files.
        //
        // 150 MiB of readahead is sized for a slow internet stream. Against a LAN
        // server it buys nothing a fraction of that doesn't, and the back buffer
        // has to be named explicitly or it silently adds its own 50 MiB.
        setOption("cache", "auto")
        setOption("demuxer-max-bytes", "32MiB")
        setOption("demuxer-max-back-bytes", "16MiB")
        setOption("audio-channels", "auto-safe")
        // Frames paced to the display, as VLC's output is. See `SmoothMotion`.
        let fps = Double(NSScreen.main?.maximumFramesPerSecond ?? 60)
        for (key, value) in SmoothMotion.options(enabled: Preference.smoothMotion.value, displayFPS: fps) {
            setOption(key, value)
        }

        Diagnostics.log("[mpv] initialising, view ready: \(view.isReady)")
        guard mpv_initialize(handle) >= 0 else {
            mpv_terminate_destroy(handle)
            self.handle = nil
            throw PlayerEngineError.engineUnavailable("mpv_initialize failed.")
        }
        openGuard.install(on: handle)

        // Ask mpv for warnings and errors before anything else happens, so a
        // failure during file load is visible rather than silent.
        // `LUMIERE_MPV_TRACE=1` raises this to verbose, which is the only way to see
        // *why* mpv refused something — a rejected hardware decoder is an info-level
        // line, so at "warn" the app could only observe that hwdec had not engaged
        // and never the reason. That cost a round of guessing.
        mpv_request_log_messages(
            handle,
            ProcessInfo.processInfo.environment["LUMIERE_MPV_TRACE"] == "1" ? "v" : "warn"
        )

        // Re-applied as properties after initialise. Set only as pre-init options
        // these do not stick, and mpv draws its own timecode over the top-left of
        // the picture — directly on top of Lumiere's Close button.
        setProperty("osd-level", "0")
        setProperty("osd-duration", "0")
        setProperty("keepaspect", "yes")

        // The render context must come after initialise and before playback.
        try view.surface?.createRenderContext(mpv: handle)

        observeProperties(handle)
        startEventPump(handle)
    }

    func observeProperties(_ handle: OpaquePointer) {
        mpv_observe_property(handle, 0, "time-pos", MPV_FORMAT_DOUBLE)
        mpv_observe_property(handle, 0, "duration", MPV_FORMAT_DOUBLE)
        mpv_observe_property(handle, 0, "pause", MPV_FORMAT_FLAG)
        mpv_observe_property(handle, 0, "eof-reached", MPV_FORMAT_FLAG)
        mpv_observe_property(handle, 0, "track-list/count", MPV_FORMAT_INT64)
    }
}
