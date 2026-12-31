import SwiftUI
import LumiereKit

/// Who is signed in, and changing the password.
struct AccountCard: View {
    let app: AppModel
    @State private var current = ""
    @State private var new = ""
    @State private var signsOutOthers = true
    @State private var message: String?
    @State private var devices: [SignedInDevice] = []

    var body: some View {
        SettingsCard(title: "Account", icon: "person.crop.circle") {
            if let session = app.client?.session {
                LabeledContent("Signed in as", value: session.userName)
                LabeledContent("Server", value: "\(session.serverName) · \(session.serverURL.host ?? "")")
            }
            SecureField("Current password", text: $current)
            SecureField("New password", text: $new)
            Toggle("Sign out my other devices", isOn: $signsOutOthers)
            SettingsNote("Phones, TVs and headsets then ask for the new password. This Mac stays signed in.")
            HStack {
                Button("Change Password") { Task { await change() } }
                    .disabled(current.isEmpty || new.count < 8)
                if let message { Text(message).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textSecondary) }
            }
            if !new.isEmpty, new.count < 8 {
                Text("At least 8 characters.").font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
            }
            Divider()
            Text("Signed-in devices").font(Theme.Font.body.weight(.semibold))
            SettingsNote("Sign out anything you no longer use, or have lost. A device unused for 90 days is signed out by itself.")
            ForEach(devices) { device in
                HStack {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(device.device.isEmpty ? device.client : device.device)
                        Text(device.current ? "This Mac" : "\(device.client) · last used \(Self.when(device.lastSeen))")
                            .font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                    }
                    Spacer()
                    if !device.current {
                        Button("Sign Out") {
                            Task {
                                do { try await app.client?.signOutDevice(device.id) } catch {
                                    app.report("Couldn't sign that device out. \(ConnectionState.message(for: error))")
                                }
                                await loadDevices()
                            }
                        }
                    }
                }
            }
        }
        .task { await loadDevices() }
    }

    private func loadDevices() async {
        guard let client = app.client else { return }
        // A failed read keeps the list and says so, rather than "no devices".
        do { devices = try await client.signedInDevices() } catch { app.report("Couldn't read the signed-in devices. \(ConnectionState.message(for: error))") }
    }

    private static func when(_ stamp: String) -> String {
        guard let date = ISO8601DateFormatter().date(from: stamp) else { return "—" }
        return date.formatted(.relative(presentation: .named))
    }

    private func change() async {
        do {
            guard let client = app.client else { return }
            let out = try await client.changePassword(current: current, new: new, signsOutOthers: signsOutOthers)
            current = ""
            new = ""
            message = !signsOutOthers ? "Changed. Your other devices stay signed in."
                : out == 0 ? "Changed. No other device was signed in."
                : "Changed. \(out) other \(out == 1 ? "sign-in" : "sign-ins") ended."
            await loadDevices()
        } catch JellyfinError.httpError(status: 403, _) {
            message = "Not changed. Check the current password."
        } catch {
            message = "Not changed. \(ConnectionState.message(for: error))"
        }
    }
}

/// Leaving the server.
struct SignOutCard: View {
    let app: AppModel
    @State private var isConfirmingSignOut = false

    var body: some View {
        SettingsCard(title: "Sign Out", icon: "rectangle.portrait.and.arrow.right") {
            if let session = app.client?.session {
                LabeledContent("Address", value: session.serverURL.absoluteString)
            }
            Button("Sign out") { isConfirmingSignOut = true }
                .foregroundStyle(Theme.Palette.danger)
                .confirmationDialog(
                    "Sign out of this server?",
                    isPresented: $isConfirmingSignOut,
                    titleVisibility: .visible
                ) {
                    Button("Sign Out", role: .destructive) { Task { await app.signOut() } }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    // Says the part that is not obvious. Forgetting *hidden items'*
                    // watch history is confirmed three sections down; this drops the
                    // entire local cache and was one misclick with no dialog at all.
                    Text("Clears what this Mac has cached, including artwork. Downloaded files go to the Trash. Nothing on the server changes, and signing back in syncs everything again.")
                }
        }
    }
}
