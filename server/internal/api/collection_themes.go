package api

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"strings"
	"time"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// minThemeSize: a theme with two titles is a coincidence, not a shelf.
const minThemeSize = 3

// ThemeCollections builds a collection for every theme that is on, room by
// room, leaving out 3D and My Videos, and keeps each one's members in step
// with the library. A theme turned off loses its collections. Titles with
// no keywords yet are asked about first, a batch a day, unless their
// library's lookups are off.
//
// lookups caps the keyword requests: the whole backlog overnight, a few when
// someone is waiting on a response.
func (h CollectionSuggestHandler) ThemeCollections(ctx context.Context, lookups int) (made, changed int) {
	if token := metadata.ReadToken(h.DataDir); token != "" {
		tmdb := metadata.NewTMDB(token)
		// The whole backlog, paced like the naming pass, within the run's
		// time: 120 a day left a rebuilt library three weeks from its themes.
		for _, t := range h.Store.UntaggedTitles(lookups) {
			if ctx.Err() != nil {
				break
			}
			time.Sleep(250 * time.Millisecond)
			words, err := tmdb.Keywords(ctx, t[1] == "Series", t[2])
			if mark, stop := keywordOutcome(err); stop {
				break
			} else if mark && err != nil {
				// TMDB has no such title: an answer, not an outage.
				h.Store.SetItemValue(t[0], "keywords:checked", "1")
				continue
			}
			if h.Store.AddTags(t[0], words) == nil {
				h.Store.SetItemValue(t[0], "keywords:checked", "1")
			}
		}
	}
	collecting.Lock()
	defer collecting.Unlock()
	// Read after the look-ups: a library can have been made private meanwhile.
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		h.Log.Warn("collections: which libraries are private could not be read", "error", err)
		return 0, 0
	}
	// Each room builds from its own list, from its own titles (2026-12-20).
	for _, private := range []bool{false, true} {
		themes, ok := h.Store.ThemesFor(private)
		if !ok {
			// An unreadable list would read as every built-in theme switched
			// on: no pass for this room until it reads again.
			h.Log.Warn("collections: themes unreadable", "private", private)
			continue
		}
		m, c := h.roomThemes(private, themes, rooms)
		made += m
		changed += c
	}
	if made+changed > 0 {
		h.Log.Info("collections: themes", "made", made, "changed", changed)
	}
	return made, changed
}

// roomThemes keeps one room's theme collections in step with its list.
func (h CollectionSuggestHandler) roomThemes(private bool, themes []store.Theme, rooms store.LibraryRooms) (made, changed int) {
	listed := map[string]bool{}
	for _, t := range themes {
		listed[t.Slug] = true
	}
	// A theme removed from this room's list takes its collection with it.
	// Unreadable, every theme would look as though it had no collection yet and
	// a second one would be made.
	all, ok := h.Store.AllThemeCollections()
	if !ok {
		h.Log.Warn("collections: theme collections unreadable", "private", private)
		return 0, 0
	}
	collectionOf := map[string]string{}
	for _, c := range all {
		if !rooms.In(c.Library, private) {
			continue
		}
		if !listed[c.Slug] {
			h.Store.DeleteContainer(c.ID)
		} else if collectionOf[c.Slug] == "" {
			collectionOf[c.Slug] = c.ID
		}
	}
	for _, theme := range themes {
		existing := collectionOf[theme.Slug]
		members, read := roomMembers(h.Store, theme, private, rooms)
		if theme.Enabled && !read {
			// A failed read is not an empty theme: its collection stays.
			h.Log.Warn("collections: theme titles unreadable", "theme", theme.Slug, "private", private)
			continue
		}
		if !theme.Enabled || len(members) < minThemeSize {
			if existing != "" {
				h.Store.DeleteContainer(existing)
			}
			continue
		}
		if existing != "" {
			h.reclaim(existing, theme)
			if a, r, err := h.Store.SyncLinks(existing, members); err != nil {
				continue
			} else if a+r > 0 {
				changed++
			}
			if theme.Rule != "" {
				h.Store.OrderLinks(existing, members)
				h.Store.DB.Exec(`UPDATE item SET overview = ? WHERE id = ? AND overview = ?`,
					themeOverview(theme), existing, aboutTheme(theme))
			}
			h.themeArt(existing, theme, members)
			continue
		}
		library := ""
		if private {
			library = h.Store.ItemLibrary(members[0])
		}
		id, err := h.Store.CreateCollectionIn(theme.Name, library, members)
		if err != nil {
			continue
		}
		h.Store.SetItemValue(id, "theme", theme.Slug)
		h.Store.SetItemValue(id, "auto:collection", "1")
		h.Store.DB.Exec(`UPDATE item SET overview = ? WHERE id = ?`, themeOverview(theme), id)
		h.themeArt(id, theme, members)
		made++
	}
	return made, changed
}

// roomMembers are the titles a theme finds in one room, 3D and My Videos left out.
// ok is false when they could not be read.
func roomMembers(s *store.Store, theme store.Theme, private bool, rooms store.LibraryRooms) (out []string, ok bool) {
	found, ok := s.ThemeMembers(theme)
	for _, m := range found {
		library := s.ItemLibrary(m)
		if in, known := rooms.Room(library); !known || in != private || rooms.Excluded[library] {
			continue
		}
		out = append(out, m)
		if theme.Limit > 0 && len(out) == theme.Limit {
			break // a ranked rule: its best, counted in this room
		}
	}
	return out, ok
}

// themeView is a theme with how many titles it finds.
type themeView struct {
	store.Theme
	Count int `json:"Count"`
}

// Themes is GET /Lumiere/Collections/Themes: the main room's list, or the
// private room's with ?private=1 (level 18), each with what it finds there.
func (h CollectionSuggestHandler) Themes(w http.ResponseWriter, r *http.Request) {
	private := inRoom(r)
	themes, ok := h.Store.ThemesFor(private)
	if !ok {
		// Never the defaults in place of a list that failed to read: the app
		// would save them back over it.
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the themes"})
		return
	}
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	out := []themeView{}
	for _, t := range themes {
		found, _ := roomMembers(h.Store, t, private, rooms)
		t.Keywords, t.Genres = append([]string{}, t.Keywords...), append([]string{}, t.Genres...)
		out = append(out, themeView{t, len(found)})
	}
	writeJSON(w, http.StatusOK, map[string]any{"Themes": out})
}

// SetThemes is POST /Lumiere/Collections/Themes {"Themes": [...]}: one room's
// whole list (?private=1 for the private room's, level 18), built-in and
// custom, then a pass so the change shows at once.
func (h CollectionSuggestHandler) SetThemes(w http.ResponseWriter, r *http.Request) {
	var body struct{ Themes []store.Theme }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"expected {\"Themes\": [...]}"})
		return
	}
	for i := range body.Themes {
		t := &body.Themes[i]
		if t.Slug == "" {
			t.Slug = "custom-" + strings.ToLower(strings.Join(strings.Fields(t.Name), "-"))
			t.Custom = true
		}
	}
	if err := h.Store.SaveThemesFor(inRoom(r), body.Themes); err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not save"})
		return
	}
	h.RunThemes(w, r)
}

// RunThemes is POST /Lumiere/Collections/Themes/Run.
func (h CollectionSuggestHandler) RunThemes(w http.ResponseWriter, r *http.Request) {
	if _, err := h.Store.LibraryRooms(); unread(w, h.Log, err) {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Minute)
	defer cancel()
	made, changed := h.ThemeCollections(ctx, 20)
	writeJSON(w, http.StatusOK, map[string]int{"Made": made, "Changed": changed})
}

// keywordOutcome decides what one keyword request's error means for the
// backlog. A title TMDB does not have is an answer: marked checked, and the
// pass moves on. It used to stop the whole pass, and the same missing title
// came first every night, so 2,500 titles never got keywords (2026-11-29).
// Anything else (no network, rate limit) stops the pass to retry tomorrow,
// without marking: no answer is not "no keywords".
func keywordOutcome(err error) (markChecked, stop bool) {
	switch {
	case err == nil:
		return true, false
	case errors.Is(err, metadata.ErrNotFound):
		return true, false
	default:
		return false, true
	}
}
