import SwiftUI

/// The materials the library cards are made of. See `CardStyle`.
extension Theme.Palette {
    /// Printed paper: a tape's label, a volume's band.
    static let label = Color.dynamic(light: 0xF3ECDD, dark: 0xE6DDCB)
    static let onLabel = Color.dynamic(light: 0x25211C, dark: 0x25211C)
    static let onLabelSoft = Color.dynamic(light: 0x5E564B, dark: 0x4F483E)
    /// A tape's shell, the window in it, and the tape wound inside.
    static let tapeShell = Color.dynamic(light: 0x34322F, dark: 0x1B1A19)
    static let tapeWindow = Color.dynamic(light: 0x171615, dark: 0x0C0B0A)
    static let tapeWound = Color.dynamic(light: 0x5A5047, dark: 0x3F372F)
    /// The line round a unit card.
    static let brass = Color.dynamic(light: 0x8A6A2E, dark: 0xB08D4F)
    /// A pencil line on animation paper.
    static let pencil = Color.dynamic(light: 0x3C5C8F, dark: 0x9DB9D9)
    static let peg = Color.dynamic(light: 0xC9C5BE, dark: 0xC9C5BE)
    static let vinyl = Color.dynamic(light: 0x1A1A1B, dark: 0x29292B)
}

extension Theme.Art {
    static let cardSize = CGSize(width: ticketWidth, height: ticketHeight)
    static let cardPosterWidth = ticketHeight * posterAspect
    /// A volume's spine, and the band round its cover.
    static let volumeSpine: CGFloat = 34
    static let volumeBand: CGFloat = 28
    /// A cel's strip of pegs, and how far it has slid from its drawing.
    static let celPegs: CGFloat = 24
    static let celSlide: CGFloat = 72
    /// How far a tape's shell is shorter than its sleeve.
    static let tapeInset: CGFloat = 12
    static let tapeLabelHeight: CGFloat = 116
    static let tapeWindowHeight: CGFloat = 50
    static let unitChamfer: CGFloat = 16
    /// A box set's spines.
    static let boxSpine: CGFloat = 26
    static let boxSpines = 5
    /// How much of a record shows beside its sleeve.
    static let recordPeek: CGFloat = 56
    static let recordNudge: CGFloat = 8
    /// How bright a poster's colour is on a spine, on a stripe and on a title bar.
    static let spineShade: Double = 0.40
    static let stripeShade: Double = 0.62
    static let barShade: Double = 0.34
}

extension Theme.Font {
    static let cardFigure = SwiftUI.Font.system(size: 20, weight: .heavy).width(.compressed)
    static let cardBand = SwiftUI.Font.system(size: 14, weight: .heavy).width(.compressed)
    static let cardSpine = SwiftUI.Font.system(size: 13, weight: .heavy).width(.compressed)
    static let cardSpineJapanese = SwiftUI.Font.system(size: 13, weight: .semibold)
    static let cardStat = SwiftUI.Font.system(size: 9, weight: .bold)
}
