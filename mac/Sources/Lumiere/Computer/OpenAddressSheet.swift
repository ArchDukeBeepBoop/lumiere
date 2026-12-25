import SwiftUI
import LumiereKit

/// Open Address…: a stream or a playlist link.
struct OpenAddressSheet: View {
    let open: (URL) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""

    private var url: URL? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed), StreamPlaylist.isStream(url) else { return nil }
        return url
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.lg) {
            Text("Open Address").font(Theme.Font.sectionHeader)
            Text("A stream (http, https, rtsp, rtmp, udp, srt) or an .m3u playlist of channels.")
                .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary)
            TextField("https://example.com/live.m3u8", text: $text)
                .textFieldStyle(.roundedBorder)
                .onSubmit(submit)
            HStack {
                Spacer()
                Button("Cancel", role: .cancel) { dismiss() }.keyboardShortcut(.cancelAction)
                Button("Open", action: submit).keyboardShortcut(.defaultAction).disabled(url == nil)
            }
        }
        .padding(Theme.Space.xl)
        .frame(width: 460)
        .glassSheet()
        .onAppear {
            if let clip = NSPasteboard.general.string(forType: .string),
               let url = URL(string: clip.trimmingCharacters(in: .whitespacesAndNewlines)),
               StreamPlaylist.isStream(url) { text = url.absoluteString }
        }
    }

    private func submit() {
        guard let url else { return }
        dismiss()
        open(url)
    }
}
