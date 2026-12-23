#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Starts the Music Maker in the foreground (launchd supervises it:
# deploy/net.blantz.music-maker.plist). Runs the jar next to this script (deployed: ~/ai-env/music-maker)
# or build/libs (dev).
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAR="$(ls -1 "$DIR"/music-maker-*.jar "$DIR"/build/libs/music-maker-*.jar 2>/dev/null | head -1 || true)"
[[ -n "$JAR" ]] || { echo "No music-maker jar next to $DIR or in build/libs" >&2; exit 1; }
mkdir -p "$DIR/logs"
[[ -e "$DIR/logs/music-maker.log" ]] && mv "$DIR/logs/music-maker.log" "$DIR/logs/music-maker.log.last"
# A ceiling on the heap: without one Java takes a quarter of the machine (30 GB on defiant) as
# its limit, so a leak or a request built to use memory could grow that far beside the models.
# The most used in two weeks was 165 MB (cluster-build#47). At the ceiling the app stops and
# launchd starts it again, rather than carrying on after an OutOfMemoryError in some thread.
exec java -Xmx512m -XX:+ExitOnOutOfMemoryError -jar "$JAR" "$@" >"$DIR/logs/music-maker.log" 2>&1 </dev/null
