package store

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"os"
	"strings"
)

// Kept is every row the library held about titles just deleted, so that Undo puts back the
// titles and not only their files. A scan names a file by its path, and four titles in five
// have an id of another kind: those came back unmatched, unwatched and in no collection.
type Kept []keptRow

type keptRow struct{ table, row string }

// keptTables hold a title under these columns. The titles themselves come first.
var keptTables = func() (out []struct{ table, columns string }) {
	add := func(table, columns string) {
		out = append(out, struct{ table, columns string }{table, columns})
	}
	add("item", "id")
	add("removed_item", "id")
	for _, t := range titleTables {
		add(t.table, "item_id")
	}
	add("user_data", "item_id")
	add("play_session", "item_id")
	add("link", "child_id,parent_id")
	add("watch_order", "item_id,collection_id")
	return out
}()

// Keep reads those rows. Asked for before Purge.
func (s *Store) Keep(ids []string) (Kept, error) {
	var out Kept
	for _, t := range keptTables {
		for start := 0; start < len(ids); start += 500 {
			batch := ids[start:min(start+500, len(ids))]
			var where []string
			var args []any
			for _, column := range strings.Split(t.columns, ",") {
				where = append(where, column+` IN (`+placeholders(len(batch))+`)`)
				for _, id := range batch {
					args = append(args, id)
				}
			}
			rows, err := s.DB.Query(`SELECT * FROM `+t.table+` WHERE `+strings.Join(where, ` OR `), args...)
			if err != nil {
				return nil, err
			}
			read, err := jsonRows(rows)
			if err != nil {
				return nil, err
			}
			for _, row := range read {
				out = append(out, keptRow{t.table, row})
			}
		}
	}
	return out, nil
}

// PutRowsBack restores the titles whose files are there again, and says how many. Called a
// second time it adds only what the first could not.
func (s *Store) PutRowsBack(kept Kept) (int, error) {
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	comes, err := comesBack(tx, kept)
	if err != nil {
		return 0, err
	}
	restored := 0
	for _, k := range kept {
		fields, err := readRow(k.row)
		if err != nil {
			return 0, err
		}
		here := true
		for _, column := range []string{"id", "item_id", "child_id", "parent_id", "collection_id"} {
			id, named := fields[column].(string)
			if !named || !here || (k.table == "item" && column != "id") {
				continue
			}
			known := false
			if here, known = comes[id]; !known {
				// The other end: a collection it was in, or a title in it.
				if err := tx.QueryRow(`SELECT EXISTS (SELECT 1 FROM item WHERE id = ?)`, id).Scan(&here); err != nil {
					return 0, err
				}
			}
		}
		if !here {
			continue
		}
		if err := insertRow(tx, "INSERT OR IGNORE", k.table, fields); err != nil {
			return 0, err
		}
		if k.table == "item" || k.table == "removed_item" {
			restored++
		}
	}
	return restored, tx.Commit()
}

// comesBack says of every deleted title whether it can come back: its file is there, and
// nothing else has been filed under it meanwhile. One without a file, a season in the show's
// own folder, comes with the rest.
func comesBack(tx *sql.Tx, kept Kept) (map[string]bool, error) {
	comes := map[string]bool{}
	var without []string
	files, there := 0, 0
	for _, k := range kept {
		if k.table != "item" && k.table != "removed_item" {
			break // the titles come first
		}
		fields, err := readRow(k.row)
		if err != nil {
			return nil, err
		}
		id, _ := fields["id"].(string)
		if inner, ok := fields["row"].(string); ok {
			if fields, err = readRow(inner); err != nil {
				return nil, err
			}
		}
		path, _ := fields["path"].(string)
		if path == "" {
			without = append(without, id)
			continue
		}
		files++
		if _, err := os.Stat(path); err != nil {
			comes[id] = false
			continue
		}
		var taken bool
		if err := tx.QueryRow(`SELECT EXISTS (SELECT 1 FROM item WHERE path = ? AND id <> ?)`, path, id).Scan(&taken); err != nil {
			return nil, err
		}
		if comes[id] = !taken; !taken {
			there++
		}
	}
	for _, id := range without {
		comes[id] = there > 0 || files == 0
	}
	return comes, nil
}

// jsonRows reads whole rows as JSON objects of column -> value.
func jsonRows(rows *sql.Rows) ([]string, error) {
	defer rows.Close()
	columns, err := rows.Columns()
	if err != nil {
		return nil, err
	}
	var out []string
	for rows.Next() {
		values := make([]any, len(columns))
		pointers := make([]any, len(columns))
		for i := range values {
			pointers[i] = &values[i]
		}
		if err := rows.Scan(pointers...); err != nil {
			return nil, err
		}
		fields := map[string]any{}
		for i, column := range columns {
			if b, ok := values[i].([]byte); ok {
				fields[column] = string(b)
			} else {
				fields[column] = values[i]
			}
		}
		encoded, err := json.Marshal(fields)
		if err != nil {
			return nil, err
		}
		out = append(out, string(encoded))
	}
	return out, rows.Err()
}

// readRow is one such row again, its whole numbers whole.
func readRow(row string) (map[string]any, error) {
	decoder := json.NewDecoder(bytes.NewReader([]byte(row)))
	decoder.UseNumber()
	var fields map[string]any
	if err := decoder.Decode(&fields); err != nil {
		return nil, err
	}
	for column, value := range fields {
		if n, ok := value.(json.Number); ok {
			if whole, err := n.Int64(); err == nil {
				fields[column] = whole
			} else if part, err := n.Float64(); err == nil {
				fields[column] = part
			}
		}
	}
	return fields, nil
}

func insertRow(tx *sql.Tx, verb, table string, fields map[string]any) error {
	columns := make([]string, 0, len(fields))
	values := make([]any, 0, len(fields))
	for column, value := range fields {
		columns = append(columns, `"`+column+`"`)
		values = append(values, value)
	}
	_, err := tx.Exec(verb+` INTO `+table+` (`+strings.Join(columns, ",")+`) VALUES (`+placeholders(len(columns))+`)`, values...)
	return err
}
