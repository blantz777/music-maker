#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Copyright (C) 2026 Brian Lantz

# Restarts the Music Maker (launchd daemon net.blantz.music-maker) and waits for its
# health endpoint.
exec "$(dirname "$0")/../cluster-build/ops/restart-service.sh" net.blantz.music-maker \
  http://localhost:8085/actuator/health 'music-maker-.*\.jar'
