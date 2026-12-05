#!/bin/bash
# Starts the Music Maker in the foreground (launchd supervises it:
# deploy/com.lantz.music-maker.plist). Runs the jar next to this script (deployed: ~/ai-env/music-maker)
# or build/libs (dev).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$(ls -1 "$DIR"/music-maker-*.jar "$DIR"/build/libs/music-maker-*.jar 2>/dev/null | head -1 || true)"
[[ -n "$JAR" ]] || { echo "No music-maker jar next to $DIR or in build/libs" >&2; exit 1; }
mkdir -p "$DIR/logs"
[[ -e "$DIR/logs/music-maker.log" ]] && mv "$DIR/logs/music-maker.log" "$DIR/logs/music-maker.log.last"
exec java -jar "$JAR" "$@" >"$DIR/logs/music-maker.log" 2>&1 </dev/null
