import SwiftUI
import LumiereKit

/// "Show in Finder" for a menu written by hand. The shared one has it in `FolderCommands`.
/// Draws nothing where there is no file on this Mac.
struct ShowInFinderCommand: View {
    let app: AppModel?
    let items: [ItemRecord]

    var body: some View {
        if let show = app?.showInFinder(items) { Button("Show in Finder", action: show) }
    }
}
