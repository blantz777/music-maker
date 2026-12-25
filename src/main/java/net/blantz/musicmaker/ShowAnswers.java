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

import java.util.List;

/**
 * What a slideshow was made from, kept in its folder ({@code answers.json}) for as long as the
 * slideshow is: what its maker asked for, and what was made of it on the way to the pictures. A
 * song's answers are kept the same way, in its {@link Song}.
 *
 * @param title the title asked for: as its maker typed it, or after the recording's name; empty
 *     when the song's was taken
 * @param songId the Music Maker song it plays, or empty
 * @param source where an uploaded recording came from: its file name, or the link it was fetched
 *     from; empty for a song
 * @param about what its maker wanted the painted pictures to bring out; may be empty
 * @param photos how many photos its maker sent; none had the pictures painted
 * @param heard the words heard in an uploaded recording, which the pictures follow; empty for a
 *     song, for photos, and for a recording with too few words
 * @param scenes what each painted picture was painted from, in order; none for photos
 */
public record ShowAnswers(
    String title,
    String songId,
    String source,
    String about,
    int photos,
    String heard,
    List<String> scenes) {

  /** Copies the scenes, so that what is kept can't be changed afterwards. */
  public ShowAnswers {
    scenes = List.copyOf(scenes);
  }
}
