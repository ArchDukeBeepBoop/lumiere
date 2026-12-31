import Foundation

/// Why a file would not open, in words that help. The player itself only says "loading failed".
public enum OpeningTrouble: Equatable, Sendable {
    /// Its size was set aside for a download that never came. Nothing can be repaired in it.
    case empty
    /// Its disk is asleep, unplugged or not answering.
    case outOfReach
    case gone

    /// How Lumiere's server answers for a file it cannot send. See its `Stream`.
    public init?(status: Int) {
        switch status {
        case 422: self = .empty
        case 503: self = .outOfReach
        case 404: self = .gone
        default: return nil
        }
    }

    /// How a file on this Mac begins: `nil` is one that could not be read. A disc image starts
    /// with 32 KB of zeros, so twice that is looked at.
    public init?(beginning: Data?) {
        guard let beginning else { self = .outOfReach; return }
        guard beginning.allSatisfy({ $0 == 0 }) else { return nil }
        self = .empty
    }

    public static let beginningLength = 64 << 10

    public var message: String {
        switch self {
        case .empty:
            return "This file is empty, because its download never finished. Download it again and put it in the same place."
        case .outOfReach:
            return "The disk with this file can't be read right now. Check that it's connected, then try again."
        case .gone:
            return "This file is no longer where it was."
        }
    }

    /// Asks the file, or the server it comes from. `nil` when neither has anything to add.
    public static func of(_ url: URL, headers: [String: String]) async -> OpeningTrouble? {
        if url.isFileURL {
            return await DiskQueue.read {
                if LocalPresence.isGone(url.path, exists: FileManager.default.fileExists(atPath:)) { return .gone }
                guard let file = try? FileHandle(forReadingFrom: url) else { return .outOfReach }
                defer { try? file.close() }
                return OpeningTrouble(beginning: try? file.read(upToCount: beginningLength) ?? Data())
            }
        }
        var request = URLRequest(url: url, timeoutInterval: 20)
        headers.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
        request.setValue("bytes=0-0", forHTTPHeaderField: "Range")
        guard let (_, answer) = try? await QuietSession.shared.data(for: request),
              let status = (answer as? HTTPURLResponse)?.statusCode else { return nil }
        return OpeningTrouble(status: status)
    }
}
