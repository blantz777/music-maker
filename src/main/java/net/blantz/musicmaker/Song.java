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
 * A finished song, as kept on disk beside its MP3.
 *
 * @param id the song's id
 * @param title its title
 * @param lyrics its lyrics, as shown
 * @param style the style tags the music model was given
 * @param request the wizard's answers it was made from
 * @param created when it was finished
 */
public record Song(
    String id, String title, String lyrics, String style, SongRequest request, Instant created) {}
