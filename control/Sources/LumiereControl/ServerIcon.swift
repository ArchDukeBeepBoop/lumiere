import AppKit
import CoreImage

/// The app's own icon at a size, for the menu's header and the Settings
/// window: in colour while the server serves, in grey when it has stopped —
/// the same two states the menu bar glyph wears.
enum ServerIcon {
    @MainActor
    static func image(lit: Bool, size: CGFloat) -> NSImage {
        let icon = NSApp.applicationIconImage ?? NSImage(size: NSSize(width: size, height: size))
        guard !lit, let tiff = icon.tiffRepresentation, let input = CIImage(data: tiff) else {
            let copy = icon.copy() as! NSImage
            copy.size = NSSize(width: size, height: size)
            return copy
        }
        let grey = input.applyingFilter("CIColorControls", parameters: ["inputSaturation": 0, "inputBrightness": -0.08])
        let rep = NSCIImageRep(ciImage: grey)
        let out = NSImage(size: NSSize(width: size, height: size))
        out.addRepresentation(rep)
        return out
    }
}
