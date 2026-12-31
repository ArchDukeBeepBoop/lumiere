package media

import (
	"database/sql"
	"image/jpeg"
	"math"
	"os"
)

// smallFrame is more than a picture of one colour takes: 6 KB at most here.
const smallFrame = 16_000

// isBlank says whether a picture shows nothing: one colour all over, or next to black. A file
// that cannot be read is not called blank.
func isBlank(path string) bool {
	file, err := os.Open(path)
	if err != nil {
		return false
	}
	defer file.Close()
	picture, err := jpeg.Decode(file)
	if err != nil {
		return false
	}
	var sum, squares, count float64
	area := picture.Bounds()
	for y := area.Min.Y; y < area.Max.Y; y += 8 {
		for x := area.Min.X; x < area.Max.X; x += 8 {
			r, g, b, _ := picture.At(x, y).RGBA()
			light := (0.299*float64(r) + 0.587*float64(g) + 0.114*float64(b)) / 257
			sum, squares, count = sum+light, squares+light*light, count+1
		}
	}
	if count == 0 {
		return false
	}
	mean := sum / count
	return mean < 14 || math.Sqrt(max(0, squares/count-mean*mean)) < 6
}

// blankFrames lists the files whose frame shows nothing. Each frame is looked at once: its tag
// is kept, and a new frame has a new one.
func blankFrames(db *sql.DB, limit int) ([]bare, error) {
	rows, err := db.Query(`
		SELECT i.id, i.path, COALESCE(i.runtime_ticks, 0), g.path, g.tag
		FROM image g JOIN item i ON i.id = g.item_id
		WHERE g.kind = 'Primary' AND g.idx = 0 AND g.path LIKE '%/frames/%' AND i.is_folder = 0 AND COALESCE(i.path, '') <> ''
		  AND NOT EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = i.id AND v.kind = 'frame:looked' AND v.value = g.tag)`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	type frame struct {
		bare
		picture, tag string
	}
	var small []frame
	for rows.Next() {
		var f frame
		if err := rows.Scan(&f.id, &f.path, &f.ticks, &f.picture, &f.tag); err != nil {
			return nil, err
		}
		if info, err := os.Stat(f.picture); err == nil && info.Size() < smallFrame {
			small = append(small, f)
		}
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	rows.Close()
	var blank []bare
	for _, f := range small {
		if !isBlank(f.picture) {
			setFrameValue(db, f.id, "frame:looked", f.tag)
		} else if len(blank) < limit {
			blank = append(blank, f.bare)
		}
	}
	return blank, nil
}
