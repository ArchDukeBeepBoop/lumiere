import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Renders the .icns from Resources/AppIcon.png, the icon's artwork.
///
/// Every size is drawn from the full 1024-pixel artwork, never downsampled
/// from another size, and macOS's icon grid is kept: the tile is 824 of 1024
/// points, centred, its corners rounded and a shadow beneath, as every Apple
/// icon since Big Sur. LumiereControl's renderer is the same file.
///
///   rendericon <output directory> <artwork.png>
@main
enum RenderIcon {
    static func main() {
        let args = CommandLine.arguments
        let directory = args.count > 1 ? args[1] : "."
        let artURL = URL(fileURLWithPath: args.count > 2 ? args[2] : "Resources/AppIcon.png")
        guard let source = CGImageSourceCreateWithURL(artURL as CFURL, nil),
              let art = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
            FileHandle.standardError.write(Data("no artwork at \(artURL.path)\n".utf8))
            exit(1)
        }
        for size in [16, 32, 64, 128, 256, 512, 1024] {
            let s = CGFloat(size)
            let c = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8,
                              bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                              bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
            c.setAllowsAntialiasing(true)
            c.interpolationQuality = .high
            let tile = s * 824 / 1024
            let inset = (s - tile) / 2
            let rect = CGRect(x: inset, y: inset, width: tile, height: tile)
            let shape = CGPath(roundedRect: rect, cornerWidth: tile * 220 / 1024,
                               cornerHeight: tile * 220 / 1024, transform: nil)
            c.saveGState()
            c.setShadow(offset: CGSize(width: 0, height: -s * 0.012), blur: s * 0.025,
                        color: CGColor(red: 0, green: 0, blue: 0, alpha: 0.3))
            c.addPath(shape)
            c.setFillColor(CGColor(red: 0.06, green: 0.06, blue: 0.14, alpha: 1))
            c.fillPath()
            c.restoreGState()
            c.addPath(shape)
            c.clip()
            c.draw(art, in: rect)
            let url = URL(fileURLWithPath: directory).appending(path: "icon_\(size).png")
            let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
            CGImageDestinationAddImage(dest, c.makeImage()!, nil)
            CGImageDestinationFinalize(dest)
        }
        print("rendered 7 sizes into \(directory)")
    }
}
