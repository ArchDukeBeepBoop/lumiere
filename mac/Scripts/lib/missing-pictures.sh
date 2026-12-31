#!/bin/bash
# How many of the server's pictures are on record with no file in its folder. A record
# says nothing about its file: 79,000 went once, and nothing noticed for half a day.
# Prints a number, or nothing when it cannot tell.
set -uo pipefail
DATA="${1:-$HOME/Library/Application Support/LumiereServer}"
[ -f "$DATA/library.db" ] || exit 1
python3 - "$DATA/library.db" <<'EOF'
import os, sqlite3, sys
from urllib.parse import quote
db = sqlite3.connect("file:" + quote(sys.argv[1]) + "?mode=ro", uri=True)
root = (db.execute("SELECT value FROM meta WHERE key = 'cache_root'").fetchone() or [None])[0]
if not root:
    sys.exit(1)
root += "/images/"
listed, missing = {}, 0
for (path,) in db.execute("""SELECT g.path FROM image g WHERE substr(g.path, 1, ?) = ?
        AND (EXISTS (SELECT 1 FROM item i WHERE i.id = g.item_id)
             OR EXISTS (SELECT 1 FROM person p WHERE p.person_id = g.item_id))""", (len(root), root)):
    folder, name = os.path.split(path)
    if folder not in listed:
        try:
            listed[folder] = set(os.listdir(folder))
        except FileNotFoundError:
            listed[folder] = set()
    missing += name not in listed[folder]
print(missing)
EOF
