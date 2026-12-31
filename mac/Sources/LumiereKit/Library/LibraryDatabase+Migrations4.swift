import GRDB

extension LibraryDatabase {
    /// Split from LibraryDatabase+Migrations3.swift for the 300-line limit.
    static func registerNewestMigrations(_ migrator: inout DatabaseMigrator) {
        migrator.registerMigration("v27_write_outbox") { db in
            // Watched ticks and favourites made while the server was away. The
            // playback outbox's sibling: kept here, sent on reconnection, and
            // protected from a sync pulling the server's older state over them.
            // One row per item and kind — a later change replaces an earlier one.
            try db.create(table: "writeOutbox") { t in
                t.column("itemId", .text).notNull()
                t.column("kind", .text).notNull()
                t.column("value", .boolean).notNull()
                t.column("recordedAt", .datetime).notNull()
                t.primaryKey(["itemId", "kind"])
            }
        }

        migrator.registerMigration("v28_item_countries") { db in
            // Where a title comes from, as ISO codes, for the grid's country
            // filter. Filled as the server's change feed carries each title
            // its countries were written for — no full re-read needed.
            try db.alter(table: "item") { t in
                t.add(column: "countries", .text)
            }
        }

        migrator.registerMigration("v29_item_romaji") { db in
            // The romaji title, for the per-library title order. See
            // `LibraryTitleOrder`. Filled as the change feed carries titles
            // the server matched on AniList.
            try db.alter(table: "item") { t in
                t.add(column: "romajiTitle", .text)
            }
        }

        migrator.registerMigration("v30_item_poster_source") { db in
            // Where each poster came from, for "Poster from AniList" on a
            // cover's menu. Filled once in bulk (`fillPosterSources`), then
            // kept current by the change feed.
            try db.alter(table: "item") { t in
                t.add(column: "posterSource", .text)
            }
        }

        migrator.registerMigration("v31_userdata_played_recent") { db in
            // History, newest first: "watched recently" found ~26,000 watched
            // rows by `played` and sorted them all to keep 120, twice a home
            // rebuild (Continue Series and Because You Watched) — 0.18 s each on
            // the real cache. With both columns in the index it walks the newest
            // in order and stops. See `HomeProfileTests`.
            try db.create(index: "userData_on_played_recent", on: "userData",
                          columns: ["played", "lastPlayedDate"], ifNotExists: true)
        }

        migrator.registerMigration("v32_item_search_file_name") { db in
            // The file's name joins the search key (`SearchKey.key(path:)`), so a
            // title renamed by the server is findable by the name on disk. Filled
            // from what is cached rather than waiting on a resync; rows the rule
            // leaves as they were are not written.
            let rows = try Row.fetchAll(db, sql: """
                SELECT id, name, seriesName, originalTitle, path, searchKey FROM item
                WHERE path IS NOT NULL AND path <> ''
                """)
            for row in rows {
                let key = SearchKey.key(name: row["name"] ?? "", seriesName: row["seriesName"],
                                        alternative: row["originalTitle"], path: row["path"])
                guard key != (row["searchKey"] as String? ?? "") else { continue }
                try db.execute(sql: "UPDATE item SET searchKey = ? WHERE id = ?",
                               arguments: [key, row["id"] as String? ?? ""])
            }
        }

        migrator.registerMigration("v33_item_release_date") { db in
            // See `ItemRecord.releaseDate`. Filled from the cache, shows from
            // their first episode, rather than waiting on a resync.
            try db.alter(table: "item") { t in t.add(column: "releaseDate", .datetime) }
            try db.execute(sql: "UPDATE item SET releaseDate = premiereDate")
            try db.execute(sql: LibraryRepository.releaseDateSQL)
            try db.create(index: "item_on_release_date", on: "item", columns: ["releaseDate"])
        }

        migrator.registerMigration("v34_title_facts") { db in
            // What the filter bar narrows and orders by, from `Lumiere/Facts`.
            // Replaced whole by each new version, so no reference to `item`: a
            // title synced later finds its facts already here.
            try db.execute(sql: """
                CREATE TABLE fact (itemId TEXT NOT NULL, kind TEXT NOT NULL, value TEXT NOT NULL,
                    PRIMARY KEY (itemId, kind, value)) WITHOUT ROWID;
                CREATE TABLE standing (itemId TEXT PRIMARY KEY NOT NULL, trending INTEGER, month INTEGER,
                    year INTEGER, overall INTEGER, best INTEGER) WITHOUT ROWID;
                CREATE TABLE factVersion (tag TEXT NOT NULL);
                """)
        }

        migrator.registerMigration("v35_item_library_type") { db in
            // A library's titles without reading its episodes: Anime was 27,000
            // rows for 875 shows, at every shelf, card and count (2026-12-27).
            try db.create(index: "item_on_library_type", on: "item",
                          columns: ["libraryId", "type", "contentDate"], ifNotExists: true)
            // One value covers nearly every row in both, and SQLite preferred
            // them to the useful ones: a genre list read all 56,000 rows.
            try db.execute(sql: "DROP INDEX IF EXISTS item_extra_type; DROP INDEX IF EXISTS item_on_serverId")
            // The change feed stamped a show it touched with the show's own date
            // instead of its newest episode's, which put it in the wrong place in
            // Latest. The feed is right now; this mends the ones already stamped.
            try LibraryRepository.refreshEveryShowDate(in: db)
        }

        migrator.registerMigration("v36_missing") { db in
            try db.alter(table: "item") { $0.add(column: "missing", .text) }
        }
    }
}
