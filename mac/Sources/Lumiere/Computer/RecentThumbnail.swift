import SwiftUI
import QuickLookThumbnailing
import LumiereKit

/// A still for a file on the Recent list, from Quick Look — the same
/// thumbnails Finder shows: a frame for the formats macOS reads (MP4, MOV,
/// M4V…), cover art for music. A file it cannot read (most MKV) keeps its icon.
///
/// Asked for at the size drawn, so the decode is bounded the way
/// `ImagePipeline`'s is, and held in a small cache so scrolling the list
/// does not ask twice.
@MainActor
enum RecentThumbnails {
    private static let cache: NSCache<NSURL, NSImage> = {
        let cache = NSCache<NSURL, NSImage>()
        cache.countLimit = 40
        return cache
    }()

    static func image(for url: URL, size: CGSize, scale: CGFloat) async -> NSImage? {
        guard url.isFileURL, await DiskQueue.exists(url.path) else { return nil }
        let key = url as NSURL
        if let hit = cache.object(forKey: key), hit.size.width >= size.width { return hit }
        let request = QLThumbnailGenerator.Request(
            fileAt: url, size: size, scale: scale, representationTypes: .thumbnail
        )
        guard let cgImage = await generate(request) else { return nil }
        let image = NSImage(cgImage: cgImage, size: NSSize(width: cgImage.width, height: cgImage.height))
        cache.setObject(image, forKey: key)
        return image
    }

    /// Nonisolated on purpose. Quick Look calls the completion on its own
    /// queue; a closure written inside this main-actor type inherits the main
    /// actor, and Swift's executor check stopped the app on Quick Look's queue
    /// at launch (1.2.0, opening on On This Computer). Same failure as the
    /// MediaPlayer artwork closure in `NowPlaying`. Only the CGImage crosses.
    nonisolated private static func generate(_ request: QLThumbnailGenerator.Request) async -> CGImage? {
        await withCheckedContinuation { continuation in
            QLThumbnailGenerator.shared.generateBestRepresentation(for: request) { thumbnail, _ in
                continuation.resume(returning: thumbnail?.cgImage)
            }
        }
    }
}
