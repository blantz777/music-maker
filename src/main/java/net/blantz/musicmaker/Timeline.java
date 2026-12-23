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

import java.util.ArrayList;
import java.util.List;

/**
 * When each picture of a slideshow is on screen, and how it moves. The pictures fill the audio's
 * whole length, crossfading into each other; when there are few pictures for a long piece they come
 * round again, so none stays much longer than {@link #LONGEST} seconds ({@link #PAINTED} for
 * painted pictures, which follow the words in order and so are better seen once). Each picture
 * moves in one of {@link #MOVES} ways, a different one each time it comes round. The page and the
 * MP4 both follow it.
 */
public final class Timeline {

  /** How long one picture fades into the next, in seconds. */
  public static final double FADE = 1.0;

  /** About the longest one picture stays, in seconds; past it the pictures come round again. */
  static final double LONGEST = 12.0;

  /** About the longest one painted picture stays, in seconds. */
  static final double PAINTED = 30.0;

  /** The ways a picture moves: 0 zooms in, 1 zooms out, 2 pans right, 3 pans left. */
  public static final int MOVES = 4;

  /** The most segments, however long the audio: the MP4 command takes one input per segment. */
  static final int MOST = 90;

  /**
   * One picture's time on screen.
   *
   * @param slide which picture, from 0
   * @param start when it starts to fade in, in seconds from the start of the audio
   * @param seconds how long it is on screen, both fades included
   * @param move how it moves meanwhile, from 0 to {@link #MOVES} - 1
   */
  public record Segment(int slide, double start, double seconds, int move) {}

  private Timeline() {}

  /**
   * Lays the pictures over the audio.
   *
   * @param seconds the audio's length
   * @param slides how many pictures there are
   * @return the segments in order; empty when there is no picture or no audio
   */
  public static List<Segment> of(final double seconds, final int slides) {
    return of(seconds, slides, false);
  }

  /**
   * Lays the pictures over the audio.
   *
   * @param seconds the audio's length
   * @param slides how many pictures there are
   * @param painted whether the pictures were painted for the audio, which lets each stay longer
   * @return the segments in order; empty when there is no picture or no audio
   */
  public static List<Segment> of(final double seconds, final int slides, final boolean painted) {
    final double longest = painted ? PAINTED : LONGEST;
    final List<Segment> segments = new ArrayList<>();
    // No picture or no audio gives a count of zero or less, so nothing is added.
    final int shown = Math.max(slides, 0);
    final int rounds = (int) Math.ceil(seconds / (shown * longest));
    final int count = Math.min(shown * rounds, Math.max(shown, MOST));
    // Each next segment starts one fade before the one before it ends.
    final double each = (seconds + (count - 1) * FADE) / count;
    for (int i = 0; i < count; i++) {
      // Plus zero: a single picture shorter than the fade would start at minus zero.
      // The round is added in, so a picture that comes round again moves another way.
      segments.add(
          new Segment(i % slides, i * (each - FADE) + 0.0, each, (i + i / slides) % MOVES));
    }
    return segments;
  }
}
