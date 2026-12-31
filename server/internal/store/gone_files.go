package store

import (
	"database/sql"
	"fmt"
	"time"
)

// Video files that have left the library, kept for a month: the smaller copy of one often
// comes only after it went, and is the same title. A trigger, since several passes delete.
const goneFileDDL = `
CREATE TABLE IF NOT EXISTS gone_file (
    id            TEXT PRIMARY KEY,
    type          TEXT NOT NULL,
    library_id    TEXT NOT NULL,
    path          TEXT NOT NULL,
    series_id     TEXT,
    series_name   TEXT,
    season        INTEGER,
    episode       INTEGER,
    extra_type    TEXT,
    runtime_ticks INTEGER,
    date_created  TEXT,
    size          INTEGER,
    gone_at       TEXT NOT NULL
)`

const goneFileTrigger = `
CREATE TRIGGER gone_file_note BEFORE DELETE ON item
WHEN OLD.is_folder = 0 AND OLD.type IN ('Movie', 'Episode', 'Video') AND OLD.runtime_ticks > 0
 AND OLD.path <> '' AND OLD.library_id <> ''
BEGIN
    INSERT INTO gone_file (id, type, library_id, path, series_id, series_name, season, episode, extra_type, runtime_ticks, date_created, size, gone_at)
    VALUES (OLD.id, OLD.type, OLD.library_id, OLD.path, OLD.series_id, OLD.series_name, OLD.parent_index_number, OLD.index_number,
            OLD.extra_type, OLD.runtime_ticks, OLD.date_created, OLD.size, strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
    ON CONFLICT(id) DO UPDATE SET type = excluded.type, library_id = excluded.library_id, path = excluded.path,
        series_id = excluded.series_id, series_name = excluded.series_name, season = excluded.season, episode = excluded.episode,
        extra_type = excluded.extra_type, runtime_ticks = excluded.runtime_ticks,
        date_created = excluded.date_created, size = excluded.size, gone_at = excluded.gone_at;
END;`

func ensureGoneFiles(db *sql.DB) error {
	for _, q := range []string{goneFileDDL, madeSmallerDDL} {
		if _, err := db.Exec(q); err != nil {
			return fmt.Errorf("gone files: %w", err)
		}
	}
	// The first of these tables, of 30 December, did not keep the size.
	var sized bool
	if err := db.QueryRow(`SELECT EXISTS (SELECT 1 FROM pragma_table_info('gone_file') WHERE name = 'size')`).Scan(&sized); err != nil {
		return fmt.Errorf("gone files: %w", err)
	}
	if !sized {
		if _, err := db.Exec(`ALTER TABLE gone_file ADD COLUMN size INTEGER`); err != nil {
			return fmt.Errorf("gone files: %w", err)
		}
	}
	for _, q := range []string{`DROP TRIGGER IF EXISTS gone_file_note`, goneFileTrigger} {
		if _, err := db.Exec(q); err != nil {
			return fmt.Errorf("gone files: %w", err)
		}
	}
	return nil
}

// ForgetOldGoneFiles drops the ones that left more than a month ago.
func ForgetOldGoneFiles(db Execer) error {
	_, err := db.Exec(`DELETE FROM gone_file WHERE gone_at < ?`, time.Now().AddDate(0, 0, -30).UTC().Format(time.RFC3339))
	return err
}

// TakePlaceOf gives a title what was watched of another, and its place in every collection
// and playlist. Of two that were both watched, the later one says where it was left.
func TakePlaceOf(db Execer, from, to string) error {
	for _, q := range []string{
		`INSERT INTO user_data (item_id, played, play_count, position_ticks, is_favorite, last_played, audio_index, subtitle_index, updated_at, source, session_id)
		 SELECT ?2, played, play_count, position_ticks, is_favorite, last_played, audio_index, subtitle_index, updated_at, source, session_id
		 FROM user_data WHERE item_id = ?1
		 ON CONFLICT(item_id) DO UPDATE SET
		    position_ticks = CASE WHEN COALESCE(excluded.last_played, '') > COALESCE(user_data.last_played, '') THEN excluded.position_ticks ELSE user_data.position_ticks END,
		    last_played = NULLIF(max(COALESCE(user_data.last_played, ''), COALESCE(excluded.last_played, '')), ''),
		    played = max(user_data.played, excluded.played), play_count = max(user_data.play_count, excluded.play_count),
		    is_favorite = max(user_data.is_favorite, excluded.is_favorite), updated_at = max(user_data.updated_at, excluded.updated_at)`,
		`DELETE FROM user_data WHERE item_id = ?1 AND ?2 <> ''`,
	} {
		if _, err := db.Exec(q, from, to); err != nil {
			return err
		}
	}
	return ReplaceMember(db, from, to)
}

// ReturnAs lets a title just added be one that left, under that one's id. Not where that title
// is in the library, or was taken out of it by hand.
func ReturnAs(tx *sql.Tx, id, old string) error {
	var held bool
	if err := tx.QueryRow(`SELECT EXISTS (SELECT 1 FROM removed_item WHERE id = ?1)
		OR EXISTS (SELECT 1 FROM item WHERE id = ?1)`, old).Scan(&held); err != nil || held {
		return err
	}
	if err := TakePlaceOf(tx, id, old); err != nil {
		return err
	}
	for _, t := range titleTables {
		if _, err := tx.Exec(`UPDATE OR REPLACE `+t.table+` SET item_id = ? WHERE item_id = ?`, old, id); err != nil {
			return err
		}
	}
	for _, q := range []string{
		`UPDATE item SET id = ?2 WHERE id = ?1`,
		`INSERT INTO change_log (item_id, removed) SELECT ?1, 1 WHERE ?2 <> ''`,
		`DELETE FROM gone_file WHERE id = ?2 AND ?1 <> ''`,
	} {
		if _, err := tx.Exec(q, id, old); err != nil {
			return err
		}
	}
	return nil
}
