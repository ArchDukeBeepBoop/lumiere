import SwiftUI

extension View {
    /// What every bar and the sidebar are drawn on: one solid colour. They were
    /// glass until 2026-12-22, removed on the Director's word. A bar sits over
    /// posters and artwork, and its text has to read over all of them.
    func barSurface() -> some View {
        background(Theme.Palette.chrome)
    }
}
