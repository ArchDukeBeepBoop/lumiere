import CoreGraphics
import Foundation

/// A picture as its pencil drawing: how much darker each spot is than the ground
/// around it, so a dark poster has lines as clear as a pale one.
public enum PencilSketch {
    static let widest = 240

    /// Opacity alone, for the view to colour. Nil if the picture cannot be read.
    public static func draw(_ image: CGImage) -> CGImage? {
        guard image.width > 0, image.height > 0 else { return nil }
        let w = min(widest, image.width), h = max(1, image.height * w / image.width)
        guard w > 8, h > 8 else { return nil }
        var grey = [UInt8](repeating: 0, count: w * h)
        guard let context = CGContext(data: &grey, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                      space: CGColorSpaceCreateDeviceGray(),
                                      bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return nil }
        context.interpolationQuality = .high
        context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        var lines = opacity(grey.map { Float($0) / 255 }, w, h)
        // Through a context: an opacity-only CGImage made from bytes comes back nil.
        return lines.withUnsafeMutableBytes { bytes in
            CGContext(data: bytes.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                      space: CGColorSpaceCreateDeviceGray(),
                      bitmapInfo: CGImageAlphaInfo.alphaOnly.rawValue)?.makeImage()
        }
    }

    static func opacity(_ grey: [Float], _ w: Int, _ h: Int) -> [UInt8] {
        let fine = blur(grey, w, h, 1), wide = blur(blur(grey, w, h, 3), w, h, 3)
        var dark = [Float](repeating: 0, count: w * h)
        for i in dark.indices { dark[i] = max(0, (wide[i] - fine[i]) / (wide[i] + 0.08)) }
        // The strongest lines are full strength; the rest follow.
        let top = dark.sorted()[min(dark.count - 1, dark.count * 965 / 1000)] + 0.02
        var out = [UInt8](repeating: 0, count: w * h)
        for y in 4..<max(4, h - 4) {
            for x in 4..<max(4, w - 4) {
                out[y * w + x] = UInt8(min(1, max(0, dark[y * w + x] / top - 0.16) * 1.15) * 255)
            }
        }
        return out
    }

    private static func blur(_ a: [Float], _ w: Int, _ h: Int, _ r: Int) -> [Float] {
        var across = a, out = a
        let n = Float(2 * r + 1)
        for y in 0..<h {
            var sum: Float = 0
            for x in -r...r { sum += a[y * w + min(max(x, 0), w - 1)] }
            for x in 0..<w {
                across[y * w + x] = sum / n
                sum += a[y * w + min(x + r + 1, w - 1)] - a[y * w + max(x - r, 0)]
            }
        }
        for x in 0..<w {
            var sum: Float = 0
            for y in -r...r { sum += across[min(max(y, 0), h - 1) * w + x] }
            for y in 0..<h {
                out[y * w + x] = sum / n
                sum += across[min(y + r + 1, h - 1) * w + x] - across[max(y - r, 0) * w + x]
            }
        }
        return out
    }
}
