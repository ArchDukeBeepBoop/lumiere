import SwiftUI
import LumiereKit

/// Settings › Server › Metadata Providers: your own keys.
struct MetadataProvidersCard: View {
    /// Only what is being typed. A stored key is never read back into a view.
    @State private var providerKeys: [String: String] = [:]
    /// Which key field has the cursor, so that leaving one saves what is in it.
    @FocusState private var focusedKeyField: String?

    var body: some View {
        SettingsCard(title: "Metadata Providers", icon: "key") {
            SettingsNote("Your server already looks titles up with its own keys. These are for fixing a wrong match from Lumiere, most often for anime.")

            ForEach(MetadataProvider.allCases) { provider in
                VStack(alignment: .leading, spacing: 2) {
                    HStack {
                        Text(provider.title)
                            .font(Theme.Font.body)
                            .foregroundStyle(Theme.Palette.textPrimary)
                        Spacer()
                        // Whether a key exists, never the key itself. Once stored, a
                        // credential has no business being read back into a view.
                        if MetadataCredentials.hasKey(for: provider) {
                            Text("Saved")
                                .font(Theme.Font.caption)
                                .foregroundStyle(Theme.Palette.success)
                            Button("Remove") {
                                MetadataCredentials.delete(provider)
                                providerKeys[provider.rawValue] = ""
                            }
                        }
                    }

                    if provider.needsKey {
                    HStack(spacing: Theme.Space.sm) {
                        SecureField(
                            provider.credentialLabel,
                            text: Binding(
                                get: { providerKeys[provider.rawValue] ?? "" },
                                set: { providerKeys[provider.rawValue] = $0 }
                            )
                        )
                        .focused($focusedKeyField, equals: provider.rawValue)
                        .onSubmit { save(provider) }

                        // Visible only with something to save. A field whose only
                        // way to commit is the Return key is a field that loses
                        // what you typed, and nothing on screen said so.
                        if !(providerKeys[provider.rawValue] ?? "").isEmpty {
                            Button("Save") { save(provider) }
                                .font(Theme.Font.caption)
                        }
                    }
                    }

                    SettingsNote(provider.helpText)
                }
                .padding(.vertical, 2)
            }
            // Leaving a field commits it. Focus moving to the next field, to
            // another control, or out of the window entirely all land here.
            .onChange(of: focusedKeyField) { previous, _ in
                guard let previous,
                      let provider = MetadataProvider(rawValue: previous) else { return }
                save(provider)
            }
            // And closing the window while the cursor is still in the field,
            // which is the one way out that never changes focus.
            .onDisappear {
                for provider in MetadataProvider.allCases { save(provider) }
            }
        }
    }

    /// Stores whatever is in a provider's field, if anything.
    ///
    /// Called from four places, and that is the fix rather than an accident:
    /// Return, the Save button, focus leaving the field, and the pane closing.
    /// It used to be reachable only by pressing Return, so a key that was typed
    /// and then clicked away from was discarded — `providerKeys` is view state
    /// and dies with the view. Nothing on screen said the key had not been kept,
    /// because from the field's point of view nothing had gone wrong.
    ///
    /// Empty is not a save: `MetadataCredentials.store` treats an empty string as
    /// a deletion, and running this over every provider on disappear would
    /// otherwise wipe the keys belonging to the fields nobody touched.
    private func save(_ provider: MetadataProvider) {
        guard let value = providerKeys[provider.rawValue],
              !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        else { return }
        try? MetadataCredentials.store(value, for: provider)
        // Cleared from memory once stored: the Keychain is the only place it lives.
        providerKeys[provider.rawValue] = ""
    }
}
