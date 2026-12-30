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
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the music model is given for a song, built from the wizard's answers: the style tags, and
 * the lyrics as they should be sung.
 */
public final class SongSound {

  /** Shortest and longest song asked of the music model, in seconds. */
  static final int MIN_SECONDS = 30;

  static final int MAX_SECONDS = 240;

  /** What the music model is given in place of lyrics when nobody sings. */
  static final String INSTRUMENTAL = "[Instrumental]";

  private SongSound() {}

  /** Seconds of music before the first line, and again after the last so the song can end. */
  static final int LEAD_SECONDS = 8;

  /** Seconds a sung line takes when the tempo is left to the music model, and at most. */
  static final int LINE_SECONDS = 5;

  /** Beats in a sung line (two bars of four), times 60: a line's seconds are this over the bpm. */
  private static final int LINE_BEAT_SECONDS = 480;

  /**
   * How long the song should be for its lyrics to be sung unhurried and for the music to end after
   * them. A line takes two bars at the tempo and never over five seconds (the model sings a slow
   * song's lines about as fast as any other's, and given more time it sings the chorus again), or
   * half a second a word when that is longer; each section has a few seconds of music around it;
   * and there is an intro and an ending. Too short a figure makes the model stop on the last word.
   *
   * @param lyrics the lyrics, with section tags
   * @param bpm beats per minute, or 0 when the tempo is left to the model
   * @return the length in seconds
   */
  public static int seconds(final String lyrics, final int bpm) {
    final int bars =
        bpm > 0 ? Math.min(LINE_SECONDS, (LINE_BEAT_SECONDS + bpm / 2) / bpm) : LINE_SECONDS;
    int sung = 0;
    int sections = 0;
    for (final String line : lyrics.lines().toList()) {
      if (line.startsWith("[")) {
        sections++;
      } else if (!line.isBlank()) {
        sung += Math.max(bars, (line.strip().split("\\s+").length + 1) / 2);
      }
    }
    return Math.clamp(2 * LEAD_SECONDS + sung + 4 * sections, MIN_SECONDS, MAX_SECONDS);
  }

  /**
   * The style tags: the style's instruments and feel, the voice, the tone, the tempo.
   *
   * @param song the wizard's answers
   * @return comma-separated tags
   */
  public static String style(final SongRequest song) {
    if (song.instrumental()) return played(song);
    final List<String> tags = new ArrayList<>();
    tags.add(Catalog.style(song.style()).map(Catalog.Style::tags).orElse(song.style()));
    tags.add(Catalog.voice(song.voice()).tags());
    // A brought song says how it should feel in its maker's words; a written one picks a tone.
    tags.add(
        song.own() ? song.feeling().toLowerCase(Locale.ROOT) : Catalog.tone(song.tone()).tags());
    tags.add(Catalog.tempo(song.tempo()).tags());
    tags.add("clear vocals");
    tags.removeIf(String::isEmpty);
    return String.join(", ", tags);
  }

  /**
   * An instrumental's tags: the style's instruments and feel without its singer, the feeling asked
   * for, the tempo.
   */
  private static String played(final SongRequest song) {
    final List<String> tags = new ArrayList<>();
    for (final String tag :
        Catalog.style(song.style()).map(Catalog.Style::tags).orElse(song.style()).split(",", -1)) {
      // "crooner vocal", "rapped vocals": the style's singer has no place here.
      if (!tag.contains("vocal")) tags.add(tag.strip());
    }
    tags.add(song.feeling().toLowerCase(Locale.ROOT));
    tags.add(Catalog.tempo(song.tempo()).tags());
    tags.add("instrumental, no vocals");
    tags.removeIf(String::isEmpty);
    return String.join(", ", tags);
  }

  /**
   * The lyrics as sung: each name replaced by how it sounds, where the giver said its spelling
   * would be sung wrong.
   *
   * @param lyrics the lyrics as shown
   * @param song the wizard's answers
   * @return the lyrics for the music model
   */
  public static String sung(final String lyrics, final SongRequest song) {
    return respell(
        respell(lyrics, song.to(), song.toSoundsLike()), song.from(), song.fromSoundsLike());
  }

  private static String respell(final String lyrics, final String name, final String soundsLike) {
    if (name.isEmpty() || soundsLike.isEmpty()) return lyrics;
    return Pattern.compile(
            "(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
        .matcher(lyrics)
        .replaceAll(Matcher.quoteReplacement(soundsLike));
  }
}
