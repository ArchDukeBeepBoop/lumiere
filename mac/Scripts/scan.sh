#!/bin/bash
# The debug and security scan of everything: the app, the server, the Android
# apps, and the copy running on this Mac. ship-all.sh runs it with every install.
#
#   ./Scripts/scan.sh              all of it, about a minute
#   ./Scripts/scan.sh --code       the three projects' sources only
#   ./Scripts/scan.sh --installed  the installed copy and its data only
#
# ✗ stops a ship. ! is worth reading and does not. Nothing here prints a key, a
# token or a title, and nothing is sent anywhere but this Mac, except that
# govulncheck reads Go's public list of known faults.
set -uo pipefail
# grep > /dev/null, never grep -q, after a pipe: -q leaves early, and pipefail then
# reads the cut-off writer as "not found".
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HERE="$(cd "$ROOT/.." && pwd)"
SERVER="$HERE/server"; [ -d "$SERVER" ] || SERVER="$HERE/server"
ANDROID="$HERE/LumiereAndroid"; [ -d "$ANDROID" ] || ANDROID="$HERE/android"
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
WHAT="${1:-all}"
FAILED=0
ok()   { echo "    ✓ $*"; }
bad()  { echo "    ✗ $*"; FAILED=1; }
note() { echo "    ! $*"; }

# none <what it means> <grep pattern> <grep arguments…>: fails on any match,
# and names files and lines only, never what matched.
none() {
	local what="$1" pattern="$2" hits; shift 2
	hits="$(grep -rnE "$pattern" "$@" 2>/dev/null | cut -d: -f1,2 | sed "s|$HERE/||" | head -5)"
	if [ -n "$hits" ]; then bad "$what:"; echo "$hits" | sed 's/^/        /'; else ok "no $what"; fi
}

scan_code() {
	echo "==> Known faults in the server's dependencies, and vet"
	(cd "$SERVER" && go vet ./... > "$WORK/vet" 2>&1; echo $? > "$WORK/vet.code") &
	local vuln; vuln="$(go env GOPATH)/bin/govulncheck"
	if [ -x "$vuln" ]; then (cd "$SERVER" && "$vuln" ./... > "$WORK/vuln" 2>&1; echo $? > "$WORK/vuln.code") & fi

	local repo tracked="$WORK/tracked"; mkdir -p "$tracked"
	for repo in "$ROOT" "$SERVER" "$ANDROID"; do
		[ -d "$repo/.git" ] || [ -f "$repo/.git" ] || continue
		git -C "$repo" ls-files -z --cached --others --exclude-standard | (cd "$repo" && xargs -0 -I{} sh -c '[ -f "$1" ] && printf "%s\0" "$PWD/$1"' _ {}) >> "$WORK/files"
	done
	wait
	[ "$(cat "$WORK/vet.code")" = 0 ] && ok "go vet" || { bad "go vet:"; head -5 "$WORK/vet"; }
	if [ -f "$WORK/vuln.code" ]; then
		[ "$(cat "$WORK/vuln.code")" = 0 ] && ok "no known fault is reachable" || { bad "govulncheck:"; grep -E "^Vulnerability|Found in|Fixed in" "$WORK/vuln" | head -12; }
	else note "govulncheck is not installed; dependencies not checked"; fi

	echo "==> Secrets in files git would take"
	local hits
	hits="$(xargs -0 grep -lIE -- '-----BEGIN [A-Z ]*PRIVATE KEY|gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{40}|AKIA[0-9A-Z]{16}|sk-[A-Za-z0-9_-]{32}|AIza[0-9A-Za-z_-]{35}|eyJ[A-Za-z0-9_-]{20,}\.eyJ' < "$WORK/files" 2>/dev/null | sed "s|$HERE/||")"
	[ -z "$hits" ] && ok "no keys or tokens" || { bad "looks like a key:"; echo "$hits" | sed 's/^/        /'; }
	hits="$(tr '\0' '\n' < "$WORK/files" | grep -E '\.(p12|pem|key|keystore|jks|token)$|/library\.db' | sed "s|$HERE/||")"
	[ -z "$hits" ] && ok "no key files or databases" || { bad "should not be in git:"; echo "$hits" | sed 's/^/        /'; }

	echo "==> Addresses the code names"
	grep -rhoE '"(https?://)?[a-z0-9-]+(\.[a-z0-9-]+)*\.(com|org|net|co|tv|io|dev|app)[/"]|https?://[a-z0-9.-]+\.(com|org|net|co|tv|io|dev|app)\b' \
		--include='*.swift' --include='*.go' --include='*.kt' --exclude='*_test.go' \
		"$ROOT/Sources" "$ROOT/Widget" "$SERVER/internal" "$SERVER/cmd" "$ANDROID"/app/src/{main,phone,tv,quest} 2>/dev/null \
		| tr -d '"' | sed -E 's|https?://||; s|/$||' | sort -u \
		| grep -vE '(^|\.)example\.com$|^(play|music\.note)\.tv$|^(golang|modernc)\.org$' > "$WORK/hosts"
	hits="$(awk '!/^#/ && NF { print $1 }' "$ROOT/Scripts/allowed-hosts.txt" | grep -vxF -f - "$WORK/hosts")"
	[ -s "$WORK/hosts" ] || bad "found no addresses at all; the check is broken"
	[ -z "$hits" ] && ok "$(wc -l < "$WORK/hosts" | tr -d ' ') addresses, every one accounted for" || { bad "not in allowed-hosts.txt:"; echo "$hits" | sed 's/^/        /'; }

	echo "==> Rules each project keeps"
	none "command run through a shell" '"(/bin/)?(sh|bash|zsh)", *"-c"' --include='*.swift' --include='*.go' --include='*.kt' --exclude='*_test.go' "$ROOT/Sources" "$SERVER/internal" "$SERVER/cmd" "$ANDROID/app/src"
	none "certificate check switched off" 'InsecureSkipVerify: *true|kCFStreamSSLValidatesCertificateChain|ALLOW_ALL_HOSTNAME|NSAllowsArbitraryLoads' --include='*.swift' --include='*.go' --include='*.kt' --include='*.plist' "$ROOT/Sources" "$ROOT/Resources" "$SERVER/internal" "$SERVER/cmd" "$ANDROID/app/src"
	none "request body read without a limit" '(NewDecoder|ReadAll)\(r\.Body\)' --include='*.go' --exclude='*_test.go' "$SERVER/internal" "$SERVER/cmd"
	none "web page given the app's own functions" 'addJavascriptInterface|setJavaScriptEnabled\(true|javaScriptEnabled = true' --include='*.kt' "$ANDROID/app/src"
	none "web session that keeps what it fetches" 'URLSession\.shared|URLSessionConfiguration\.default' --include='*.swift' --exclude='QuietSession.swift' "$ROOT/Sources"
	# A route on `mux` answers before sign-in; everything else is on `authed`.
	hits="$(grep -hoE '^\s*mux\.Handle(Func)?\("[^"]+"' "$SERVER/cmd/lumiered/main.go" | grep -oE '"[^"]+"' | tr -d '"' | sort)"
	local open; open="$(printf '%s\n' '/' 'GET /Lumiere/Setup' 'GET /QuickConnect/Enabled' 'GET /System/Info/Public' 'GET /Users/Public' 'GET /health/live' 'POST /Lumiere/Setup/Account' 'POST /Users/AuthenticateByName' | sort)"
	[ "$hits" = "$open" ] && ok "only the seven known routes answer before sign-in" || { bad "routes answering without a sign-in changed:"; diff <(echo "$open") <(echo "$hits") | grep '^[<>]' | sed 's/^/        /'; }
	if [ -d "$ANDROID" ]; then
		grep -q 'android:allowBackup="false"' "$ANDROID/app/src/main/AndroidManifest.xml" && ok "Android backs up no sign-in" || bad "Android may back up the sign-in"
	fi
}

scan_installed() {
	local app="/Applications/Lumiere.app" support="$HOME/Library/Application Support" base="http://127.0.0.1:8098"
	[ -d "$app" ] || { note "Lumiere is not installed on this Mac"; return; }
	echo "==> The installed app"
	codesign --verify --deep --strict "$app" 2>/dev/null && ok "signature whole" || bad "signature broken"
	local program
	for program in "$app" "$app/Contents/Resources/lumiered"; do
		codesign -dv "$program" 2>&1 | grep 'flags=.*runtime' > /dev/null && ok "$(basename "$program"): hardened runtime" || bad "$(basename "$program"): no hardened runtime"
	done

	echo "==> Its files"
	local folder
	for folder in "$support/Lumiere" "$support/Lumiere/Credentials" "$support/LumiereServer" "$support/LumiereServer Backups"; do
		[ -d "$folder" ] || continue
		[ "$(stat -f %Lp "$folder")" = 700 ] && ok "$(basename "$folder"): this user only" || bad "$(basename "$folder") can be read by others"
	done
	if find "$support/Lumiere/Credentials" "$support/LumiereServer" -maxdepth 1 -type f \( -path '*/Credentials/*' -o -name '*.token' -o -name '*.key' \) ! -perm 600 2>/dev/null | grep . > /dev/null; then
		bad "a stored key can be read by others"; else ok "stored keys: this user only"; fi
	[ -s "$HOME/Library/Caches/com.lumiere.client/Cache.db" ] && [ "$(sqlite3 -readonly "$HOME/Library/Caches/com.lumiere.client/Cache.db" 'select count(*) from cfurl_cache_response' 2>/dev/null || echo 0)" -gt 0 ] \
		&& bad "macOS's web cache holds what the app fetched" || ok "nothing in macOS's web cache"

	echo "==> Private names outside the private room"
	# How many and where, never which. The server looks by itself once a day too.
	local names; names="$("$app/Contents/Resources/lumiered" -find-private-names 2>/dev/null)"
	case $? in
		0) ok "none in logs, settings, crash reports or caches" ;;
		1) bad "found:"; echo "$names" | sed 's/^/        /' ;;
		*) note "could not look everywhere, so nothing is known${names:+: $names}" ;;
	esac

	echo "==> The running server"
	if ! curl -sf -m 5 "$base/System/Info/Public" > /dev/null; then note "not running; not asked"; else
		answer() { curl -s -m 10 -o /dev/null -w '%{http_code}' "$@"; }
		local route wrong=""
		for route in Items UserViews Shows/NextUp Library/Health Lumiere/Devices Lumiere/Changes Users/Me; do
			[ "$(answer "$base/$route")" = 401 ] || wrong="$wrong $route"
		done
		[ -z "$wrong" ] && ok "asks for a sign-in" || bad "answers without a sign-in:$wrong"
		[ "$(answer -H 'X-Emby-Token: not-a-token' "$base/Items")" = 401 ] && ok "refuses a made-up token" || bad "accepts a made-up token"
		[ "$(answer -H 'Host: evil.example.com' "$base/System/Info/Public")" = 403 ] && [ "$(answer -H 'Origin: https://evil.example.com' "$base/System/Info/Public")" = 403 ] \
			&& ok "refuses web pages and borrowed names" || bad "a web page can reach it"
		lsof -nP -a -c lumiered -iTCP -sTCP:LISTEN 2>/dev/null | awk 'NR > 1 { print $9 }' | grep -vE '^(127\.|10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.|\[::1\])' | grep . > /dev/null \
			&& bad "listens beyond the home network" || ok "listens on this Mac and the home network only"
	fi

	echo "==> Its pictures"
	local missing; missing="$("$ROOT/Scripts/lib/missing-pictures.sh" 2>/dev/null)"
	case "$missing" in
		0) ok "every picture on record is there" ;;
		"") note "the picture folder could not be read, so nothing is known" ;;
		*) note "$missing pictures are missing; the server brings them back by itself" ;;
	esac

	echo "==> Trouble in the last day"
	local since log; since="$(date -v-24H +%Y-%m-%dT%H:%M:%S)"; log="$support/LumiereServer/logs/lumiered.log"
	if [ -f "$log" ]; then
		local errors; errors="$(awk -v s="time=$since" '$1 >= s && /level=ERROR|panic/' "$log" | wc -l | tr -d ' ')"
		[ "$errors" = 0 ] && ok "no server errors" || note "$errors server errors: ./Scripts/report.sh"
	else note "no server log, so nothing is known"; fi
	local crashes; crashes="$(find "$HOME/Library/Logs/DiagnosticReports" -maxdepth 1 -iname '*lumiere*' -mtime -1 2>/dev/null | wc -l | tr -d ' ')"
	[ "$crashes" = 0 ] && ok "no crash reports" || note "$crashes crash reports in ~/Library/Logs/DiagnosticReports"
	# What reads strangers' files, against each project's newest release. Homebrew
	# still lists those for every Mac, though it builds none for Intel.
	"$ROOT/Scripts/media/build.sh" --check > /dev/null && ok "media libraries match sources.txt" || note "media libraries: run Scripts/media/build.sh, then ship"
	if command -v brew > /dev/null; then
		local newer; newer="$(awk '!/^#/ && NF && $1 !~ /^(jinja2|markupsafe|fast_float|vulkan-headers)$/ { print $1, $2 }' "$ROOT/Scripts/media/sources.txt" | sed 's/^lcms2/little-cms2/' > "$WORK/have"
			brew info --json=v2 $(cut -d' ' -f1 "$WORK/have") 2>/dev/null | python3 -c '
import json, sys
have = dict(l.split() for l in open(sys.argv[1]))
found = json.load(sys.stdin)["formulae"]
print(" ".join(f["name"] + " " + f["versions"]["stable"] for f in found if have.get(f["name"]) != f["versions"]["stable"]))' "$WORK/have" 2>/dev/null || echo unknown)"
		[ -z "$newer" ] && ok "media libraries are the newest releases" || note "newer releases: $newer (Scripts/media/sources.txt)"
	fi
}

[ "$WHAT" = "--installed" ] || scan_code
[ "$WHAT" = "--code" ] || scan_installed
[ $FAILED = 0 ] && echo "==> Scan clean" || echo "==> Scan found something to fix"
exit $FAILED
