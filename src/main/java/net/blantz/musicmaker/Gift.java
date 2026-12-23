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
 * A song given to someone: what its gift page shows before the song plays.
 *
 * @param id the gift's id, which is in the page's link
 * @param songId the song given
 * @param showId the slideshow that plays with it, or empty for the song alone
 * @param from who it is from, as shown on the page
 * @param note the giver's words to the person it is for; may be empty
 * @param created when the gift page was made
 */
public record Gift(
    String id, String songId, String showId, String from, String note, Instant created) {}
