package main

import (
	"expvar"
	"log/slog"
	"net"
	"net/http"
	"net/http/pprof"

	"lumiere-server/internal/api"
	"lumiere-server/internal/background"
	"lumiere-server/internal/config"
)

// built is stamped by LumiereControl's bundle script beside commit.
var built = ""

// stampBuild publishes which build this is: in /System/Info/Public, which
// Settings › About shows, and in /debug/vars.
func stampBuild() {
	api.Build = commit
	if built != "" {
		api.Build += " · " + built
	}
	expvar.NewString("build").Set(api.Build)
	expvar.Publish("background_panics", expvar.Func(func() any { return background.Panics() }))
}

// startDebug serves /debug/vars and /debug/pprof on cfg.DebugAddr, a loopback
// port of its own, when one is given — never on the server's own port, never
// to the network, never by default. With it, a profile of the launch burst is
// `go tool pprof http://127.0.0.1:6060/debug/pprof/profile?seconds=20` while
// the app opens, with no rebuild.
func startDebug(cfg config.Config, log *slog.Logger) {
	if cfg.DebugAddr == "" {
		return
	}
	host, _, err := net.SplitHostPort(cfg.DebugAddr)
	if ip := net.ParseIP(host); err != nil || ip == nil || !ip.IsLoopback() {
		log.Warn("debug: refused — the address must be loopback", "addr", cfg.DebugAddr)
		return
	}
	mux := http.NewServeMux()
	mux.Handle("GET /debug/vars", expvar.Handler())
	mux.HandleFunc("/debug/pprof/", pprof.Index)
	mux.HandleFunc("/debug/pprof/cmdline", pprof.Cmdline)
	mux.HandleFunc("/debug/pprof/profile", pprof.Profile)
	mux.HandleFunc("/debug/pprof/symbol", pprof.Symbol)
	mux.HandleFunc("/debug/pprof/trace", pprof.Trace)
	log.Info("debug: serving vars and profiles", "addr", cfg.DebugAddr)
	background.Go("debug", func() {
		if err := http.ListenAndServe(cfg.DebugAddr, api.LocalOnly(cfg.DebugAddr, mux)); err != nil {
			log.Warn("debug: stopped", "error", err)
		}
	})
}
