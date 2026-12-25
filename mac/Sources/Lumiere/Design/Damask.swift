import AppKit
import LumiereKit
import SwiftUI

/// The private room's page: damask, a tone above the background colour.
/// One tile, made once off the main thread and repeated; it never animates.
@MainActor
enum Damask {
    private(set) static var tile: NSImage?

    static func make() async -> NSImage? {
        if let tile { return tile }
        let pixels = await Task.detached(priority: .userInitiated) { DamaskPattern.pixels(scale: 2) }.value
        let across = DamaskPattern.width * 2, down = DamaskPattern.height * 2
        guard let provider = CGDataProvider(data: Data(pixels) as CFData),
              let image = CGImage(
                width: across, height: down, bitsPerComponent: 8, bitsPerPixel: 16, bytesPerRow: across * 2,
                space: CGColorSpaceCreateDeviceGray(),
                bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
        else { return nil }
        let made = NSImage(cgImage: image, size: NSSize(width: DamaskPattern.width, height: DamaskPattern.height))
        tile = made
        return made
    }
}

struct DamaskLayer: View {
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage(Preference.roomDamask.name) private var isOn = Preference.roomDamask.defaultValue
    @State private var tile = Damask.tile

    var body: some View {
        let shows = isOn && app?.isShowingPrivateLibraries == true
        ZStack {
            if shows, let tile {
                Image(nsImage: tile)
                    .resizable(resizingMode: .tile)
                    .renderingMode(.template)
                    .foregroundStyle(Theme.Palette.damaskThread)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task(id: shows) { if shows, tile == nil { tile = await Damask.make() } }
    }
}

/// The ground of a page that paints its own, so the damask is on it too.
struct PageGround: View {
    var body: some View {
        ZStack {
            Theme.Palette.canvas
            DamaskLayer()
        }
    }
}
