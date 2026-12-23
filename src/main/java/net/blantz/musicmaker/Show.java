/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.musicmaker;

import java.time.Instant;

/**
 * A finished slideshow, as kept on disk beside its audio and pictures.
 *
 * @param id the slideshow's id
 * @param title its title
 * @param songId the Music Maker song it plays, or empty for uploaded audio
 * @param seconds the audio's length
 * @param slides how many pictures it has
 * @param painted whether the pictures were painted for it (false: the user's own photos)
 * @param created when it was finished
 */
public record Show(
    String id,
    String title,
    String songId,
    double seconds,
    int slides,
    boolean painted,
    Instant created) {}
