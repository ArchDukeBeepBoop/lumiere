import SwiftUI

/// The folder view's own commands, at the top of the shared menu.
///
/// A file in a folder opens straight into the player, so its page — the
/// episode with its show around it, or a film's — had no way in from there;
/// and moving a file meant Finder and a rescan. Both are nil everywhere else.
struct FolderCommands: View {
    let actions: MetadataActions

    var body: some View {
        if actions.showDetails != nil || actions.moveTo != nil {
            if let showDetails = actions.showDetails {
                Button(actions.showDetailsLabel, action: showDetails)
            }
            if let moveTo = actions.moveTo {
                Button("Move To…", action: moveTo)
            }
            Divider()
        }
    }
}
