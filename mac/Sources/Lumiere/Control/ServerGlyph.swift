import AppKit

/// The server, drawn small enough for the menu bar: a rack of drives, as in
/// the app icon's own glyph.
///
/// A template image — pure shape, which macOS tints for a light or dark bar
/// and inverts while the menu is open — so state is carried by shape, not
/// colour: while the server serves, its drives' lights are filled; stopped,
/// they are empty rings.
enum ServerGlyph {

    static func image(running: Bool) -> NSImage {
        let image = NSImage(size: NSSize(width: 18, height: 18), flipped: false) { rect in
            draw(in: rect, running: running)
            return true
        }
        image.isTemplate = true
        return image
    }

    private static func draw(in rect: NSRect, running: Bool) {
        NSColor.black.setStroke()
        NSColor.black.setFill()
        // The cabinet: tall, rounded, centred.
        let body = NSRect(x: rect.midX - 5.5, y: rect.minY + 1.5, width: 11, height: 15)
        let cabinet = NSBezierPath(roundedRect: body, xRadius: 2, yRadius: 2)
        cabinet.lineWidth = 1.4
        cabinet.stroke()
        // Four bays, top to bottom, parted by lines.
        let bays = 4
        let bay = body.height / CGFloat(bays)
        let rules = NSBezierPath()
        rules.lineWidth = 1
        for i in 1..<bays {
            let y = body.maxY - bay * CGFloat(i)
            rules.move(to: NSPoint(x: body.minX, y: y))
            rules.line(to: NSPoint(x: body.maxX, y: y))
        }
        rules.stroke()
        // A light in each of the top two bays, and a slot beside it.
        for i in 0..<2 {
            let y = body.maxY - bay * (CGFloat(i) + 0.5)
            let light = NSBezierPath(ovalIn: NSRect(x: body.minX + 2, y: y - 1, width: 2, height: 2))
            if running { light.fill() } else { light.lineWidth = 0.8; light.stroke() }
            let slot = NSBezierPath()
            slot.lineWidth = 1
            slot.move(to: NSPoint(x: body.maxX - 4.5, y: y))
            slot.line(to: NSPoint(x: body.maxX - 2, y: y))
            slot.stroke()
        }
    }
}
