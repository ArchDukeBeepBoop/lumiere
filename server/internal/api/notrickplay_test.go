package api

import (
	"reflect"
	"strings"
	"testing"

	"lumiere-server/internal/jellyfin"
	"lumiere-server/internal/store"
)

// regression: trickplay is gone, and stays gone.
//
// Scrubbing previews took 7 GB for 6,486 of 45,000 files — the whole library
// would not have fitted on the disk — and were made by decoding the file being
// watched, on the Mac playing it. Removed 2026-11-12. An item must not offer
// them and the settings must not offer to make them: a client that sees either
// asks for sheets that no longer exist.
func TestNothingOffersTrickplay(t *testing.T) {
	for name, v := range map[string]any{
		"an item":      jellyfin.BaseItem{},
		"the settings": store.ServerSettings{},
	} {
		typ := reflect.TypeOf(v)
		for i := 0; i < typ.NumField(); i++ {
			field := strings.ToLower(typ.Field(i).Name)
			for _, word := range []string{"trickplay", "preview", "quiet"} {
				if strings.Contains(field, word) {
					t.Errorf("%s still has the field %s", name, typ.Field(i).Name)
				}
			}
		}
	}
}
