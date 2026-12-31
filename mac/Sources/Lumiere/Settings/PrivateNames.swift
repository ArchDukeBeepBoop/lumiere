import SwiftUI
import LumiereKit

/// Private libraries a page counts instead of naming, with the room closed, until Show
/// Names is pressed. One made private while the page is open keeps its row.
@MainActor
struct UnnamedLibraries {
    private(set) var ids: Set<String>

    init(_ app: AppModel) { ids = app.isShowingPrivateLibraries ? [] : app.privateLibraryIds }

    func names(_ id: String) -> Bool { !ids.contains(id) }
    mutating func nameAll() { ids = [] }
}

/// "3 private libraries", and the way to see which.
struct UnnamedLibrariesRow: View {
    let count: Int
    let onShow: () -> Void

    var body: some View {
        if count > 0 {
            HStack {
                Label(count == 1 ? "1 private library" : "\(count) private libraries", systemImage: "eye.slash")
                    .foregroundStyle(Theme.Palette.textSecondary)
                Spacer(minLength: 0)
                Button("Show Names") { Task { if await AppModel.mayShowPrivateNames() { onShow() } } }
            }
        }
    }
}
