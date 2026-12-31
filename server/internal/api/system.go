// Package api implements the endpoints the Lumiere client actually calls.
// One file per group in LUMIERE_API_SPEC.md §4.
package api

import (
	"encoding/json"
	"net/http"
)

// PublicSystemInfo is GET /System/Info/Public — the first request any client
// makes, and the one that decides whether an address is a Jellyfin server at all.
//
// Field names and their exact spelling come from the spec §3.1. Lumiere reads
// four of them and requires one: a null Id makes it reject the address with
// "that answered, but it isn't a Jellyfin server", whatever else is correct.
type PublicSystemInfo struct {
	ServerName             string `json:"ServerName"`
	Version                string `json:"Version"`
	Id                     string `json:"Id"`
	LocalAddress           string `json:"LocalAddress"`
	StartupWizardCompleted bool   `json:"StartupWizardCompleted"`
	ProductName            string `json:"ProductName"`
	// Reported because Jellyfin reports it and some clients display it. It is
	// the one field here that is a fact about the machine rather than a claim.
	OperatingSystem string `json:"OperatingSystem"`
	// LumiereAPI is which of Lumiere's own routes this server has. Not in
	// Jellyfin's shape: the app compares it with what it needs, so an app
	// newer than its server says "update the server" instead of failing
	// feature by feature with generic errors.
	LumiereAPI int `json:"LumiereApi"`
	// LumiereBuild is the commit and build date, so Settings › About can say
	// exactly which server is answering. Empty from `go run`.
	LumiereBuild string `json:"LumiereBuild,omitempty"`
}

// Build is this binary's commit and date, set at start. See cmd/lumiered.
var Build string

// APILevel is bumped whenever a route the app depends on is added.
//
//	1  library health, episode orders, subtitle sync window
//	2  the subtitle queue
//	3  frames on demand, the queue by show and its retry
//	4  health findings can be ignored and restored
//	5  the last Move to Trash can be undone
//	6  misfiled episodes can be moved to their season, and moved back
//	7  smart collections and anime franchises
//	8  a frame from the file on request; scrubbing previews gone
//	9  the drive rests until a client is used (AlwaysWorks setting)
//	10 episode credits, and a person's titles by kind of credit (PersonTypes)
//	11 the collections holding a title (Items/{id}/Collections), themes left out
//	12 poster sources and the poster preference
//	13 people scoped to libraries (Persons?LibraryIds=, ExcludeLibraryIds=)
//	14 smart collections in the private room (?Room=private), videos included
//	15 VLC playlist import (Lumiere/Playlists/Import) and the room's playlists
//	16 moving files and folders in the folder view (Lumiere/Items/Move)
//	17 a collection's named rows (Lumiere/CollectionShelves/{id}): anime by women creators
//	18 theme collections room by room (Collections/Themes?private=1), matching by name too
//	19 items by tag (Items?Tags=a|b), every tag held, an episode by its show's
//	20 the storage page (Lumiere/Stats?private=1): sizes, ratings, watched and unwatched
//	21 music shelves, radio and loudness (Lumiere/Music/Shelf, /Radio, Items/{id}/Loudness)
//	22 a sign-in renewed (Lumiere/Devices/Renew), every episode with no subtitles queued (Subtitles/Queue/Missing), artists' photos
//	23 what titles can be filtered and ordered by (Lumiere/Facts): trending, popular, status, languages
//	24 lists that name titles are one room's (?Room=private on Overview, Items/Removed, SmartCollections/Choices,
//	   Collections/Suggestions, Subtitles/Queue), and a removed title goes to the Trash without coming back first
//	25 library health for one room, one kind whole, and what is ignored brought back one by one
//	26 copies compared (File on a health part), several to the Trash with one Undo (Items/Trash),
//	   other devices signed out with a password change
//	27 a library by the Mac's filter and orders, for the apps that keep no copy of it (Libraries/{id}/Titles
//	   and /Choices), and a show's episodes counted without its specials (LumiereEpisodes)
//	28 what is playing goes on on another device (Lumiere/Continue)
//	29 what to take on a trip (Lumiere/Pack)
//	30 what making videos smaller has freed, and what would free the most next (Lumiere/Smaller)
//	31 moving to the top of a library, and folders named by their path (Lumiere/Items/Move)
//	32 a move is in the library at once (Lumiere/Items/Move says Settled), and one made in Finder too (Items/Followed)
//	33 what each device runs, and whether an update waits for it (Lumiere/Devices)
const APILevel = 33

// Identity is what this server calls itself. Held rather than computed per
// request because the Id must not change between two requests — see identity.go.
type Identity struct {
	ServerID   string
	ServerName string
	// Version reported to clients. Lumiere displays it and branches on nothing,
	// but a Jellyfin-shaped version string keeps any other client's version
	// sniffing on a path it has seen before.
	Version      string
	LocalAddress string
}

// SystemHandler serves the public system info.
type SystemHandler struct {
	Identity Identity
}

func (h SystemHandler) PublicInfo(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, PublicSystemInfo{
		ServerName:             h.Identity.ServerName,
		Version:                h.Identity.Version,
		Id:                     h.Identity.ServerID,
		LocalAddress:           h.Identity.LocalAddress,
		StartupWizardCompleted: true,
		ProductName:            "Lumiere Server",
		OperatingSystem:        "Darwin",
		LumiereAPI:             APILevel,
		LumiereBuild:           Build,
	})
}

// writeJSON is the one place a response body is encoded, so the content type and
// the error path cannot drift between handlers.
func writeJSON(w http.ResponseWriter, status int, body any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(body); err != nil {
		// The status is already sent; there is nothing to do but leave a trace.
		// Silently swallowing this is how a truncated body becomes a mystery.
		http.Error(w, "", http.StatusInternalServerError)
	}
}
