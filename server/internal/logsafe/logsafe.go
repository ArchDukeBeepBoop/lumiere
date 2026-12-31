// Package logsafe keeps the private room's files out of the server's log.
//
// The log is a plain file read by anyone at this Mac, and the scan and repair
// passes write paths — a private library's paths name what is in it. Found on
// 2026-12-14: thousands of lines naming private titles. Any value inside a
// private library's folder is replaced before the line is written; nothing
// else changes. One prefix check per value against a handful of folders.
package logsafe

import (
	"context"
	"log/slog"
	"regexp"
	"strings"
	"sync/atomic"
)

// Hidden is what a private path becomes in the log.
const Hidden = "(in a private library)"

var roots atomic.Pointer[[]string]

// names are the private libraries' own names. A value that is exactly one is
// hidden; see SetPrivateNames.
var names atomic.Pointer[map[string]bool]

// SetPrivateNames replaces the names a log value may not be.
func SetPrivateNames(list []string) {
	set := make(map[string]bool, len(list))
	for _, n := range list {
		set[n] = true
	}
	names.Store(&set)
}

// SetPrivateRoots names the private libraries' folders. Called at start and
// whenever the app changes which libraries are private.
func SetPrivateRoots(paths []string) {
	clean := make([]string, 0, len(paths))
	for _, p := range paths {
		p = strings.TrimRight(p, "/")
		if p != "" {
			clean = append(clean, p+"/")
		}
	}
	roots.Store(&clean)
}

// HideEveryPath is for when the private folders cannot be read: which paths may be
// written is then not known.
func HideEveryPath() { roots.Store(&[]string{"/"}) }

// question is what follows an address's "?". A lookup that fails says the whole address,
// and with it the title that was looked for.
var question = regexp.MustCompile(`(https?://[^\s"?]+)\?[^\s"]*`)

// Redact is the value as the log may show it.
func Redact(s string) string {
	s = question.ReplaceAllString(s, "$1?…")
	if set := names.Load(); set != nil && (*set)[s] {
		return Hidden
	}
	list := roots.Load()
	if list == nil {
		return s
	}
	for _, root := range *list {
		if strings.Contains(s, root) || s+"/" == root {
			return Hidden
		}
	}
	return s
}

// Handler wraps another and redacts every attribute on the way through.
type Handler struct{ next slog.Handler }

func New(next slog.Handler) Handler { return Handler{next} }

func (h Handler) Enabled(ctx context.Context, l slog.Level) bool { return h.next.Enabled(ctx, l) }

func (h Handler) Handle(ctx context.Context, r slog.Record) error {
	out := slog.NewRecord(r.Time, r.Level, Redact(r.Message), r.PC)
	r.Attrs(func(a slog.Attr) bool {
		out.AddAttrs(redactAttr(a))
		return true
	})
	return h.next.Handle(ctx, out)
}

func (h Handler) WithAttrs(attrs []slog.Attr) slog.Handler {
	clean := make([]slog.Attr, len(attrs))
	for i, a := range attrs {
		clean[i] = redactAttr(a)
	}
	return Handler{h.next.WithAttrs(clean)}
}

func (h Handler) WithGroup(name string) slog.Handler { return Handler{h.next.WithGroup(name)} }

func redactAttr(a slog.Attr) slog.Attr {
	v := a.Value.Resolve()
	switch v.Kind() {
	case slog.KindString:
		return slog.String(a.Key, Redact(v.String()))
	case slog.KindGroup:
		group := v.Group()
		clean := make([]any, len(group))
		for i, g := range group {
			clean[i] = redactAttr(g)
		}
		return slog.Group(a.Key, clean...)
	case slog.KindAny:
		// Errors carry paths in their text: "open /Volumes/…: permission denied".
		if text := v.String(); Redact(text) != text {
			return slog.String(a.Key, Redact(text))
		}
	}
	return a
}
