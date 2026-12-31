package api

import (
	"cmp"
	"encoding/json"
	"log/slog"
	"net/http"
	"strconv"
	"time"

	"lumiere-server/internal/handoff"
	"lumiere-server/internal/store"
)

// ContinueHandler moves what is playing from one of an account's devices to
// another, at the same second. Nothing of it is written down.
type ContinueHandler struct {
	Store *store.Store
	Desk  *handoff.Desk
	Log   *slog.Logger
}

// sendingFor is how long the sender is held for the other device to take it.
const sendingFor = 12 * time.Second

// Register adds the routes.
func (h ContinueHandler) Register(mux *http.ServeMux) {
	mux.HandleFunc("GET /Lumiere/Continue", h.devices)
	mux.HandleFunc("POST /Lumiere/Continue", h.send)
	mux.HandleFunc("GET /Lumiere/Continue/Waiting", h.waiting)
	mux.HandleFunc("DELETE /Lumiere/Continue/{id}", h.answer)
}

// others are the account's other devices that can take a title: those running the
// same app as the one that asks, used within the month.
func (h ContinueHandler) others(r *http.Request) ([]store.OtherDevice, error) {
	sess, _ := SessionFrom(r.Context())
	return h.Store.OtherDevices(sess.AccountID, watchingFrom(r), CredentialsFrom(r.Header).Client, time.Now().AddDate(0, -1, 0))
}

// place is what the desk knows a device of this account by.
func place(r *http.Request, device string) string {
	sess, _ := SessionFrom(r.Context())
	return sess.AccountID + "/" + device
}

func (h ContinueHandler) devices(w http.ResponseWriter, r *http.Request) {
	list, err := h.others(r)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"lookup failed"})
		return
	}
	type device struct {
		ID   string `json:"Id"`
		Name string `json:"Name"`
		Kind string `json:"Kind"`
		Open bool   `json:"Open"`
	}
	out := []device{}
	for _, d := range list {
		open, kind := h.Desk.Open(place(r, d.ID))
		out = append(out, device{d.ID, cmp.Or(d.Name, "A device"), kind, open})
	}
	writeJSON(w, http.StatusOK, map[string]any{"Devices": out})
}

func (h ContinueHandler) send(w http.ResponseWriter, r *http.Request) {
	var ask struct {
		To       string
		Item     string
		Position float64
	}
	err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&ask)
	item := store.NormalizeID(ask.Item)
	if err != nil || item == "" || ask.Position < 0 {
		writeJSON(w, http.StatusBadRequest, errorBody{"a title and a position"})
		return
	}
	list, err := h.others(r)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"lookup failed"})
		return
	}
	for _, d := range list {
		if d.ID != ask.To {
			continue
		}
		to := place(r, d.ID)
		// Asked before it is sent: one that is shut finds it on opening, and nobody is kept waiting for that.
		open, _ := h.Desk.Open(to)
		hold := sendingFor
		if !open {
			hold = 0
		}
		_, kind := h.Desk.Open(place(r, store.DeviceKey(watchingFrom(r))))
		offer := handoff.Offer{Item: item, Position: ask.Position, From: deviceName(r), Kind: kind}
		taken := h.Desk.Send(to, offer, hold, r.Context().Done())
		h.Log.Info("sent to another device", "item", item, "device", d.ID, "open", open, "taken", taken)
		writeJSON(w, http.StatusOK, map[string]bool{"Open": open, "Taken": taken})
		return
	}
	writeJSON(w, http.StatusNotFound, errorBody{"no such device"})
}

func (h ContinueHandler) waiting(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	wait, _ := strconv.Atoi(q.Get("wait"))
	kind := q.Get("kind")
	if kind != "phone" && kind != "tv" && kind != "headset" {
		kind = ""
	}
	me := place(r, store.DeviceKey(watchingFrom(r)))
	offer := h.Desk.Listen(me, kind, q.Get("seen"), time.Duration(min(max(wait, 0), 55))*time.Second, r.Context().Done())
	if offer == nil {
		w.WriteHeader(http.StatusNoContent)
		return
	}
	writeJSON(w, http.StatusOK, offer)
}

func (h ContinueHandler) answer(w http.ResponseWriter, r *http.Request) {
	me := place(r, store.DeviceKey(watchingFrom(r)))
	if !h.Desk.Answer(me, r.PathValue("id"), r.URL.Query().Get("taken") == "1") {
		writeJSON(w, http.StatusNotFound, errorBody{"it has gone"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
