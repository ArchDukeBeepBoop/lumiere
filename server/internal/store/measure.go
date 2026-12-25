package store

import "database/sql"

// measureTables lets SQLite count what its indexes hold, so it picks the right
// one: without the counts it guesses, and the common lists took a third longer
// (measured on a copy of the real library, 2026-12-24). SQLite skips a table
// that has not changed much, so only the first start pays, about a second.
// Not fatal: a library that cannot be measured is still served.
func measureTables(db *sql.DB) {
	_, _ = db.Exec(`PRAGMA optimize = 0x10002`)
}
