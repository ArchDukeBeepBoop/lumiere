import CoreGraphics
import Foundation
import GRDB

/// A library of loose videos in folders, for looking at the folder view. Only when asked for
/// (`LUMIERE_DEMO_FOLDERS=1`), so that the other pictures stay as they were.
extension DemoFixtures {
    static let folderLibrary = "demo-clips"
    static var hasFolders: Bool { ProcessInfo.processInfo.environment["LUMIERE_DEMO_FOLDERS"] == "1" }

    /// Folder, its videos, and how long each is.
    private static let folders: [(path: String, videos: [String], minutes: Int)] = [
        ("Harbour Walks", ["Harbour Walks - 01 - The Old Pier [1080p]", "Harbour Walks - 02 - Low Tide [1080p]", "Harbour Walks - 03 - Fog Bell [1080p]",
                           "Harbour Walks - 04 - Night Ferry [1080p]", "Harbour Walks - 05 - Salt Market [1080p]", "Harbour Walks - 06 - Last Light [1080p]",
                           "Harbour Walks - 07 - The Long Wall [1080p]"], 23),
        ("Garden 2024", ["First frost", "Pruning the pear"], 6),
        ("Kite Festival", ["Kite Festival, the whole afternoon, recorded from the hill above the lake"], 74),
        ("Workshop", ["Dovetails", "Sharpening a plane", "Gluing up the bench"], 18),
        ("Trips/Coast by Train", ["Day one", "Day two", "Day three", "The viaduct"], 31),
        ("Trips/Lakes", ["Rowing out", "The island"], 12),
        ("Trips/Winter Mountains", ["Hut to hut", "The pass", "Snow at night", "Going down", "The valley road", "Home"], 44),
        ("School Plays", ["The Lantern Maker", "A Winter Court"], 58),
        ("Birds", ["Heron", "Wren", "Swifts over the church", "Owl box, week one", "Owl box, week two", "Owl box, week three"], 4),
        ("Old Tapes", ["Tape 3", "Tape 7", "Tape 11", "Tape 12"], 88),
        ("No Pictures Yet", ["Scan 0001"], 0),
    ]

    static func seedFolders(database: LibraryDatabase, pipeline: ImagePipeline, now: Date) async throws {
        var records: [(ItemRecord, UserDataRecord?)] = [], count = 0
        var made: Set<String> = []
        for (index, folder) in folders.enumerated() {
            var path = "/clips", parent = folderLibrary
            for step in folder.path.split(separator: "/") {
                path += "/" + step
                let id = "folder-" + path
                if made.insert(path).inserted {
                    var record = ItemRecord.syntheticFolder(path: path, libraryId: folderLibrary)
                    record.id = id
                    record.serverId = serverId
                    record.parentId = parent
                    records.append((record, nil))
                }
                parent = id
            }
            for (number, name) in folder.videos.enumerated() {
                count += 1
                var video = ItemRecord.syntheticFolder(path: path + "/" + name + ".mkv", libraryId: folderLibrary)
                video.id = "clip-\(count)"
                (video.serverId, video.type, video.name, video.isFolder, video.parentId) = (serverId, "Video", name, false, parent)
                if folder.minutes > 0 {
                    video.primaryTag = "tag-clip-\(count)"
                    video.runTimeTicks = Int64(folder.minutes + number * 3) * 600_000_000
                }
                video.setDateCreated(now.addingTimeInterval(-Double(index * index * 6 + number) * 86_400))
                var seen: UserDataRecord?
                if number == 0 {
                    seen = UserDataRecord(itemId: video.id, from: nil, updatedAt: now)
                    if index % 2 == 0 { seen?.played = true } else { seen?.playbackPositionTicks = (video.runTimeTicks ?? 0) / 3 }
                }
                records.append((video, seen))
                await seedStill(video, hue: Double((count * 47) % 360) / 360, pipeline: pipeline)
            }
        }
        let seeded = records
        try await database.writer.write { db in
            try db.execute(sql: "INSERT INTO library (id, serverId, name, collectionType, sortIndex) VALUES (?, ?, 'Home Videos', 'homevideos', 9)",
                           arguments: [folderLibrary, serverId])
            for (record, seen) in seeded {
                try record.insert(db)
                try seen?.insert(db)
            }
        }
    }

    private static func seedStill(_ video: ItemRecord, hue: Double, pipeline: ImagePipeline) async {
        guard let tag = video.primaryTag else { return }
        for width in Set([64, 100, 120, 160, 200, 240, 280, 320, 400, 480, 560].map { Downsample.requestWidth(forDisplayWidth: CGFloat($0), screenScale: 2) }) {
            guard let data = backdrop(hue: hue, width: width) else { continue }
            await pipeline.seedDiskCache(data, for: JellyfinImageURL.cacheKey(itemId: video.id, kind: .primary, tag: tag, maxWidth: width))
        }
    }
}
