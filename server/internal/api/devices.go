package api

import (
	"net/http"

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
	writeJSON(w, http.StatusOK, map[string]any{"Devices": list})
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
