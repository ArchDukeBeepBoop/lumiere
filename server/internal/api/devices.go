package api

import (
	"encoding/json"
	"net/http"
	"os"
	"path/filepath"

	"lumiere-server/internal/store"
)

// Devices is GET /Lumiere/Devices: this account's sign-ins.
func (h AuthHandler) Devices(w http.ResponseWriter, r *http.Request) {
	sess, ok := SessionFrom(r.Context())
	if !ok {
		unauthorized(w)
		return
	}
	list, err := h.Store.SignedInDevices(sess.AccountID, sess.Token)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"lookup failed"})
		return
	}
	for i := range list {
		list[i].Update = updateFor(h.DataDir, list[i])
	}
	writeJSON(w, http.StatusOK, map[string]any{"Devices": list})
}

// updateFor says whether a newer copy of a device's app waits here: "waiting", "none", or
// "" when which app it is, its build, or the copy here is not known.
func updateFor(dataDir string, d store.SignedInDevice) string {
	if d.Build == 0 || (d.Channel != "tv" && !channels[d.Channel]) {
		return ""
	}
	dir := filepath.Join(dataDir, "android")
	if d.Channel != "tv" {
		dir = filepath.Join(dir, d.Channel)
	}
	var here struct{ VersionCode int }
	raw, err := os.ReadFile(filepath.Join(dir, "version.json"))
	if err != nil || json.Unmarshal(raw, &here) != nil || here.VersionCode == 0 {
		return ""
	}
	if here.VersionCode > d.Build {
		return "waiting"
	}
	return "none"
}

// SignOutDevice is DELETE /Lumiere/Devices/{id}: that device is signed out
// at once, as a lost phone should be.
func (h AuthHandler) SignOutDevice(w http.ResponseWriter, r *http.Request) {
	sess, ok := SessionFrom(r.Context())
	if !ok {
		unauthorized(w)
		return
	}
	done, err := h.Store.SignOutDevice(sess.AccountID, r.PathValue("id"))
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not sign out"})
		return
	}
	if !done {
		writeJSON(w, http.StatusNotFound, errorBody{"no such device"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// RenewSignIn is POST /Lumiere/Devices/Renew: a new token for this device, with no
// password asked. The old one goes on working until the device, having kept the new
// one, signs it out: an answer lost on the way must not sign anyone out.
func (h AuthHandler) RenewSignIn(w http.ResponseWriter, r *http.Request) {
	sess, ok := SessionFrom(r.Context())
	if !ok {
		unauthorized(w)
		return
	}
	token, err := randomHex32()
	if err != nil {
		h.Log.Error("cannot mint a token", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"token"})
		return
	}
	creds := CredentialsFrom(r.Header)
	if err := h.Store.IssueToken(token, sess.AccountID, store.SessionInfo{
		Client: creds.Client, Device: creds.Device, DeviceID: creds.DeviceID, Version: creds.Version,
	}); err != nil {
		h.Log.Error("cannot store the token", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"token"})
		return
	}
	h.Log.Info("sign-in renewed", "client", creds.Client, "device", creds.Device)
	writeJSON(w, http.StatusOK, map[string]string{"AccessToken": token})
}
