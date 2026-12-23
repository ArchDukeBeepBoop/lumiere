import SwiftUI
import LumiereKit

/// The one Back button: at the head of the pill, in the same place on every page,
/// above the pill's dimming. macOS's own arrow is kept away because it lives in
/// the window's toolbar, which `WindowChrome` hides. See `BackTrail`.
struct BackButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "chevron.left")
                .font(Theme.Glyph.md(.semibold))
                .foregroundStyle(Theme.Palette.textPrimary)
                .frame(width: 32, height: 32)
                .background(Circle().fill(Theme.Palette.surfaceRaised))
                .frame(width: 44, height: 40)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .labelledHelp("Back")
    }
}

private struct PushedPageKey: EnvironmentKey { static let defaultValue = false }

extension EnvironmentValues {
    /// Whether this page was opened over a section, rather than being one.
    var isPushedPage: Bool {
        get { self[PushedPageKey.self] }
        set { self[PushedPageKey.self] = newValue }
    }
}

extension View {
    /// Every page the shell opens over a section.
    func pushedPage() -> some View {
        navigationBarBackButtonHidden(true).environment(\.isPushedPage, true)
    }

    /// Back calls `back` while `isInside`, before it closes the page.
    func stepsBack(while isInside: Bool, _ back: @escaping () -> Void) -> some View {
        modifier(StepsBack(isInside: isInside, back: back))
    }
}

private struct StepsBack: ViewModifier {
    let isInside: Bool
    let back: () -> Void
    @State private var id = UUID()
    @Environment(\.isPushedPage) private var isPushed

    func body(content: Content) -> some View {
        content
            .onAppear { update(isInside) }
            .onChange(of: isInside) { update(isInside) }
            .onDisappear { BackTrail.shared.withdraw(id) }
    }

    private func update(_ inside: Bool) {
        if inside { BackTrail.shared.offer(id, isPushed: isPushed, back: back) } else { BackTrail.shared.withdraw(id) }
    }
}
