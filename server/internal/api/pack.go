package api

import (
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"

	"lumiere-server/internal/jellyfin"
	"lumiere-server/internal/store"
)

// PackHandler is POST /Lumiere/Pack[?Room=private]: what to take on a trip of so many
// minutes, in so many bytes, from what is being watched, starred or new. Each title comes
// with the size of its file. Without a body, a long trip from all three.
type PackHandler struct {
	Store *store.Store
	Log   *slog.Logger
}

// Longer lists than this are nobody's, and each id is a term of a query.
const packMost = 2_000

func (h PackHandler) Pack(w http.ResponseWriter, r *http.Request) {
	ask := struct {
		Minutes            int
		Bytes              int64
		From               []string
		Skip, Except, Have []string
	}{Minutes: 24 * 60, From: []string{"watching", "starred", "new"}}
	err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&ask)
	if (err != nil && !errors.Is(err, io.EOF)) || ask.Minutes < 0 || ask.Bytes < 0 || len(ask.Skip) > 20 || len(ask.Except) > packMost || len(ask.Have) > packMost {
		writeJSON(w, http.StatusBadRequest, errorBody{"not a trip"})
		return
	}
	trip := store.PackAsk{Minutes: min(ask.Minutes, 14*24*60), Bytes: ask.Bytes, Private: inRoom(r), Skip: ask.Skip}
	for _, from := range ask.From {
		trip.Watching = trip.Watching || from == "watching"
		trip.Starred = trip.Starred || from == "starred"
		trip.New = trip.New || from == "new"
	}
	for _, id := range ask.Except {
		trip.Except = append(trip.Except, store.NormalizeID(id))
	}
	for _, id := range ask.Have {
		trip.Have = append(trip.Have, store.NormalizeID(id))
	}
	items, err := h.Store.Pack(trip)
	if err != nil {
		h.Log.Error("packing for a trip failed", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"query failed"})
		return
	}
	out := jellyfin.ItemsResponse{Items: ItemsHandler{Store: h.Store, Log: h.Log}.wire(items), TotalRecordCount: len(items)}
	for i := range out.Items {
		out.Items[i].LumiereSize = items[i].Size
	}
	writeJSON(w, http.StatusOK, out)
}
