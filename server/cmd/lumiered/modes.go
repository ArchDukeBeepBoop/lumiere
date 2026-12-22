package main

import (
	"log/slog"
	"net/http"

	"lumiere-server/internal/api"
)

// The other modes of the binary and the request log. Split from main.go for
// the 300-line rule.

// logging is the request log. See api.RequestLog.
func logging(log *slog.Logger, next http.Handler) http.Handler { return api.RequestLog(log, next) }
