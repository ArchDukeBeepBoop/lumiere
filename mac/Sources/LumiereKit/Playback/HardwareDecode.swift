import Foundation

/// The `hwdec` value handed to mpv: which hardware decoders to try, in order.
///
/// Zero-copy first, copy-back second. Zero-copy hands VideoToolbox's surfaces
/// straight to the renderer, and this embedding (libmpv's OpenGL render API on
/// Homebrew's mpv 0.41) has no interop to receive them — so asking for
/// `videotoolbox` alone was refused, and mpv does not fall back to copy-back by
/// itself: it decoded *everything* in software. H.264 and HEVC, which this Mac
/// decodes in hardware, cost the CPU a full software decode on the same main
/// thread the picture is drawn on. Measured 2026-12-01 with mpv on its own:
/// `videotoolbox,videotoolbox-copy` decodes the H.264, 10-bit HEVC and 4K HDR10
/// fixtures in hardware ("Using hardware decoding (videotoolbox-copy)").
///
/// Copy-back reads each frame into system memory — but a software decode
/// already makes every frame there, so it costs no more than what it replaces,
/// and if zero-copy ever becomes available it is still taken first. AV1 stays in
/// software: this Mac has no AV1 hardware (`hardwareDecodeCodecs`).
public enum HardwareDecode {
    public static let preferred = "videotoolbox,videotoolbox-copy"

    /// A software filter (flip, deinterlace) needs frames it can read, which
    /// only copy-back gives it.
    public static func mpvValue(softwareFilters: Bool) -> String {
        softwareFilters ? "videotoolbox-copy" : preferred
    }
}
