package store

import "database/sql"

// FileCheck is what one look at a video's file found.
type FileCheck struct{ ID, Path, Fingerprint, Missing string }

const isVideoFile = `i.is_folder = 0 AND COALESCE(i.path, '') <> '' AND i.extra_type IS NULL
	AND i.type IN ('Movie', 'Episode', 'Video')`

// FilesToCheck lists the videos whose file has not been looked at, newest first.
func (s *Store) FilesToCheck() ([]FileCheck, error) {
	return s.fileChecks(`SELECT i.id, i.path, '', '' FROM item i WHERE ` + isVideoFile + `
		AND NOT EXISTS (SELECT 1 FROM file_check c WHERE c.item_id = i.id) ORDER BY i.date_created DESC`)
}

// IncompleteFiles lists those with something missing, and which version of the file that was.
func (s *Store) IncompleteFiles() ([]FileCheck, error) {
	return s.fileChecks(`SELECT i.id, i.path, COALESCE(c.fingerprint, ''), i.missing FROM item i
		LEFT JOIN file_check c ON c.item_id = i.id WHERE i.missing IS NOT NULL AND COALESCE(i.path, '') <> ''`)
}

func (s *Store) fileChecks(query string) (out []FileCheck, err error) {
	err = s.eachRow(query, func(scan func(...any) error) error {
		var c FileCheck
		if err := scan(&c.ID, &c.Path, &c.Fingerprint, &c.Missing); err != nil {
			return err
		}
		out = append(out, c)
		return nil
	})
	return out, err
}

// SaveFileChecks keeps what a run of looks found. An item's own row is written only where the
// answer is another, as every write there is sent to the apps.
func (s *Store) SaveFileChecks(checks []FileCheck) error {
	if len(checks) == 0 {
		return nil
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, c := range checks {
		if _, err := tx.Exec(`INSERT INTO file_check (item_id, fingerprint) VALUES (?, ?)
			ON CONFLICT(item_id) DO UPDATE SET fingerprint = excluded.fingerprint`, c.ID, c.Fingerprint); err != nil {
			return err
		}
		missing := sql.NullString{String: c.Missing, Valid: c.Missing != ""}
		if _, err := tx.Exec(`UPDATE item SET missing = ?1 WHERE id = ?2 AND missing IS NOT ?1`, missing, c.ID); err != nil {
			return err
		}
	}
	return tx.Commit()
}
