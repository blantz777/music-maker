#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Checks and builds the Music Maker (Java + frontend), copies run.sh to
# ~/ai-env/music-maker; cluster-build/ops/activate.sh puts the jar there (keeping the previous releases),
# restarts it and smoke-tests it (a failure rolls back). SKIP_CHECKS=1 skips the checks. Any failed step
# stops the script.
set -euo pipefail

# --rollback: the previous release, restarted and smoke-tested; --list: the releases kept.
case "${1:-}" in --rollback | --list) exec "$(dirname "$0")/../cluster-build/ops/activate.sh" music-maker "$1" ;; esac
GIT="$(cd "$(dirname "$0")/.." && pwd)"
APP_HOME="$HOME/ai-env/music-maker"

cd "$GIT/cluster-build"
[[ "${SKIP_CHECKS:-0}" == 1 ]] || ./check-all.sh music-maker
./gradlew :music-maker:clean :music-maker:bootJar
mkdir -p "$APP_HOME"
cp "$GIT/music-maker/run.sh" "$APP_HOME/"
"$GIT/cluster-build/ops/activate.sh" music-maker "$GIT"/music-maker/build/libs/music-maker-*.jar
