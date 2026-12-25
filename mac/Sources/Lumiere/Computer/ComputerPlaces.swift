import AppKit
import SwiftUI
import LumiereKit

/// The browser's left column: what was opened lately, the folders films tend
/// to be in, the drives connected now, and the folders added to the library.
struct ComputerPlaces: View {
    let model: ComputerModel
    let added: [LibraryRecord]
    let isAdding: Bool
    let openAdded: (LibraryRecord) -> Void
    let addFolder: () -> Void

    @State private var drives: [URL] = Self.connectedDrives()

    static let width: CGFloat = 190

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xxs) {
                row("Recent", icon: "clock", isCurrent: model.place == .recent) { model.go(to: .recent) }
                heading("This Mac")
                ForEach(Self.home, id: \.url) { place in
                    row(place.name, icon: place.icon, isCurrent: model.folder == place.url) { model.go(to: .folder(place.url)) }
                }
                if !drives.isEmpty {
                    heading("Drives")
                    ForEach(drives, id: \.self) { drive in
                        row(FileManager.default.displayName(atPath: drive.path), icon: "externaldrive",
                            isCurrent: model.folder == drive) { model.go(to: .folder(drive)) }
                    }
                }
                heading("Added Folders")
                ForEach(added) { folder in
                    row(folder.name, icon: "folder", isCurrent: false) { openAdded(folder) }
                        .help("\(folder.itemCount ?? 0) files, browsed as a library")
                }
                row(isAdding ? "Reading…" : "Add Folder…", icon: "plus", isCurrent: false, action: addFolder)
                    .disabled(isAdding)
            }
            .padding(.vertical, Theme.Space.sm)
        }
        .frame(width: Self.width)
        .onReceive(NSWorkspace.shared.notificationCenter.publisher(for: NSWorkspace.didMountNotification)) { _ in
            drives = Self.connectedDrives()
        }
        .onReceive(NSWorkspace.shared.notificationCenter.publisher(for: NSWorkspace.didUnmountNotification)) { _ in
            drives = Self.connectedDrives()
        }
    }

    private func heading(_ text: String) -> some View {
        Text(text)
            .font(Theme.Font.caption.weight(.semibold))
            .foregroundStyle(Theme.Palette.textMuted)
            .padding(.horizontal, Theme.Space.md)
            .padding(.top, Theme.Space.lg)
    }

    private func row(_ title: String, icon: String, isCurrent: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Theme.Space.sm) {
                Image(systemName: icon).foregroundStyle(Theme.Palette.accent).frame(width: 18)
                Text(title).lineLimit(1).truncationMode(.middle)
                Spacer(minLength: 0)
            }
            .font(Theme.Font.body)
            .foregroundStyle(Theme.Palette.textPrimary)
            .padding(.horizontal, Theme.Space.md)
            .padding(.vertical, Theme.Space.xs)
            .background(isCurrent ? Theme.Palette.surfaceRaised : .clear,
                        in: RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isCurrent ? .isSelected : [])
    }

    /// Named, never read, until one is clicked: macOS asks before an app first
    /// looks in Desktop or Downloads, and only a click should bring that up.
    private static let home: [(name: String, icon: String, url: URL)] = {
        func place(_ directory: FileManager.SearchPathDirectory, _ name: String, _ icon: String) -> (String, String, URL)? {
            FileManager.default.urls(for: directory, in: .userDomainMask).first.map { (name, icon, $0) }
        }
        return [place(.moviesDirectory, "Movies", "film"), place(.downloadsDirectory, "Downloads", "arrow.down.circle"),
                place(.desktopDirectory, "Desktop", "menubar.dock.rectangle"), place(.musicDirectory, "Music", "music.note"),
                ("Home", "house", FileManager.default.homeDirectoryForCurrentUser)].compactMap { $0 }
    }()

    private static func connectedDrives() -> [URL] {
        (FileManager.default.mountedVolumeURLs(includingResourceValuesForKeys: nil, options: [.skipHiddenVolumes]) ?? [])
            .filter { $0.path.hasPrefix("/Volumes/") }
            .sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }
    }
}
