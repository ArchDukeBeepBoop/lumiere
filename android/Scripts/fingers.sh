#!/bin/bash
# Builds the headset's finger reader, app/src/quest/native/fingers.c, into the
# app. Needs Homebrew's llvm and lld, and no NDK. Run it after changing
# fingers.c: a test fails until the library in the app is the one built from it.
set -euo pipefail
cd "$(dirname "$0")/../app/src/quest"
OUT=jniLibs/arm64-v8a
mkdir -p "$OUT"
SUM="$(shasum -a 256 native/fingers.c | cut -d' ' -f1)"
"$(brew --prefix llvm)/bin/clang" --target=aarch64-linux-android34 -std=c11 -O2 -Wall -Wextra -Werror \
	-ffreestanding -fno-stack-protector -fno-asynchronous-unwind-tables -fvisibility=hidden -fPIC \
	-DSOURCE="\"$SUM\"" -shared -nostdlib -fuse-ld=lld \
	-Wl,-soname,libfingers.so -Wl,-z,max-page-size=16384 -Wl,--hash-style=both -Wl,--no-undefined -Wl,-s \
	native/fingers.c -o "$OUT/libfingers.so"
ls -l "$OUT/libfingers.so"
