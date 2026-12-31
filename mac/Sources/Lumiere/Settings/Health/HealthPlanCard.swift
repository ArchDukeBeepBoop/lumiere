import SwiftUI
import LumiereKit

/// What "Mend What Lumiere Can" would do, each part to be left out, before any of it is done.
struct HealthPlanCard: View {
    let steps: [HealthPlan.Step]
    let app: AppModel
    let desk: HealthDesk
    let close: () -> Void

    @State private var leftOut: Set<HealthMend> = []

    private var chosen: [HealthMend] { steps.map(\.mend).filter { !leftOut.contains($0) } }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            Text("This is what will be done. Nothing is deleted.")
                .font(Theme.Font.body.weight(.medium)).foregroundStyle(Theme.Palette.textPrimary)
            ForEach(steps) { step in
                Toggle(isOn: Binding { !leftOut.contains(step.mend) } set: { on in
                    if on { leftOut.remove(step.mend) } else { leftOut.insert(step.mend) }
                }) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("\(step.mend.job) (\(step.count.formatted()))").font(Theme.Font.body).foregroundStyle(Theme.Palette.textPrimary)
                        Text(step.mend.says).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .toggleStyle(.checkbox)
            }
            HStack(spacing: Theme.Space.sm) {
                Button("Mend \(chosen.count == 1 ? "This" : "These \(chosen.count)")") {
                    let mends = chosen
                    close()
                    Task { await desk.mend(mends, app) }
                }
                .buttonStyle(.borderedProminent)
                .disabled(chosen.isEmpty || desk.isWorking)
                Button("Not Now", action: close)
            }
        }
        .padding(Theme.Space.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card, style: .continuous))
    }
}
