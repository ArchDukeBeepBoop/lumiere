import Foundation

extension JellyfinClient {
    struct Pack: Decodable, Sendable {
        struct Title: Decodable, Sendable {
            let item: JellyfinItem
            let bytes: Int64
            private enum Keys: String, CodingKey { case size = "LumiereSize" }
            init(from decoder: Decoder) throws {
                item = try JellyfinItem(from: decoder)
                bytes = try decoder.container(keyedBy: Keys.self).decodeIfPresent(Int64.self, forKey: .size) ?? 0
            }
        }
        let Items: [Title]
    }

    /// What to take for so long in so much room, from one room only. `except`: shows and films not wanted. `have`: what
    /// is here already. Server level 29.
    func pack(minutes: Int, bytes: Int64, from: [TripSource], except: Set<String>, have: Set<String>, room: Bool) async throws -> Pack {
        let ask: [String: any Sendable] = ["Minutes": minutes, "Bytes": bytes, "From": from.map(\.rawValue),
                                           "Except": except.sorted(), "Have": have.sorted()]
        return try await send(Pack.self, path: "Lumiere/Pack", method: "POST", query: Self.roomQuery(room),
                              body: try JSONSerialization.data(withJSONObject: ask))
    }
}

public extension LibraryRepository {
    /// See `JellyfinClient.pack`. Nothing the room that is open may not name.
    func pack(minutes: Int, bytes: Int64, from: [TripSource], except: Set<String>, have: Set<String>, room: Bool) async throws -> [PackedTitle] {
        let answer = try await client.pack(minutes: minutes, bytes: bytes, from: from, except: except, have: have, room: room)
        try await cache(items: answer.Items.map(\.item))
        let sizes = Dictionary(answer.Items.map { ($0.item.id, $0.bytes) }, uniquingKeysWith: { first, _ in first })
        return await visible(try await entriesById(answer.Items.map(\.item.id))).map {
            PackedTitle(entry: $0, bytes: sizes[$0.id] ?? 0)
        }
    }
}
