import Foundation

/// Where the server's access token and any provider keys are kept.
///
/// Files, not the Keychain, which is weaker on purpose: anything running as
/// this user can read them. A Keychain item is bound to the binary's signature,
/// so every rebuild raised a password prompt that blocked launch. The token is
/// good for one server on the local network and can be revoked there.
///
/// Mode 0600, in the app's own Application Support folder, kept out of
/// backups.
public enum TokenStore {

    /// One file per purpose, keyed like the Keychain accounts it replaces.
    private static func url(for account: String) throws -> URL {
        let base = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true
        )
        .appendingPathComponent("Lumiere", isDirectory: true)
        .appendingPathComponent("Credentials", isDirectory: true)

        try FileManager.default.createDirectory(
            at: base, withIntermediateDirectories: true,
            // The directory too: a 0700 directory means the file cannot be reached
            // by another account even if its own mode were ever wrong.
            attributes: [.posixPermissions: 0o700]
        )
        return base.appendingPathComponent("\(account).token")
    }

    public static func store(_ value: String, account: String) throws {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        // Clearing the field removes the credential rather than storing an empty
        // one, so "delete my key" needs no separate control.
        guard !trimmed.isEmpty else {
            delete(account: account)
            return
        }
        let url = try url(for: account)
        try Data(trimmed.utf8).write(to: url, options: [.atomic])
        try FileManager.default.setAttributes(
            [.posixPermissions: 0o600], ofItemAtPath: url.path
        )
    }

    public static func value(account: String) -> String? {
        guard let url = try? url(for: account),
              let data = try? Data(contentsOf: url),
              let value = String(data: data, encoding: .utf8),
              !value.isEmpty
        else { return nil }
        return value
    }

    @discardableResult
    public static func delete(account: String) -> Bool {
        guard let url = try? url(for: account) else { return false }
        return (try? FileManager.default.removeItem(at: url)) != nil
    }
}
