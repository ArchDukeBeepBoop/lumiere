import Foundation
import ImageIO
import UniformTypeIdentifiers

/// A picture from this Mac, made ready for the server. It keeps the kinds every client can
/// draw, up to 32 MB. A photo from a phone (HEIC), a scan (TIFF) or a larger file goes as a
/// JPEG instead of being refused.
public enum UploadPicture {
    static let kept: [UTType] = [.jpeg, .png, .gif, .webP, .bmp]
    static let most = 32 << 20

    /// Nil when the file holds no picture. Reads and may decode: never on the main thread.
    public static func prepared(_ data: Data) -> (data: Data, mimeType: String)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let name = CGImageSourceGetType(source) as String?, let type = UTType(name) else { return nil }
        if data.count <= most, kept.contains(type), let mime = type.preferredMIMEType { return (data, mime) }
        let size = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 3840,
            kCGImageSourceCreateThumbnailWithTransform: true,
        ] as CFDictionary
        let out = NSMutableData()
        guard let picture = CGImageSourceCreateThumbnailAtIndex(source, 0, size),
              let jpeg = CGImageDestinationCreateWithData(out, UTType.jpeg.identifier as CFString, 1, nil)
        else { return nil }
        CGImageDestinationAddImage(jpeg, picture, [kCGImageDestinationLossyCompressionQuality: 0.92] as CFDictionary)
        return CGImageDestinationFinalize(jpeg) ? (out as Data, "image/jpeg") : nil
    }
}
