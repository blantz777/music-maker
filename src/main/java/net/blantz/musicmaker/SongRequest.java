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

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The wizard's answers. Text is trimmed and capped; a missing answer is the empty string.
 *
 * @param to the first name of the person the song is for
 * @param from the first name of the person giving it
 * @param toSoundsLike how {@code to} is said, when its spelling would be sung wrong
 * @param fromSoundsLike how {@code from} is said
 * @param occasion the reason for the song
 * @param relationship what {@code to} is to {@code from} ("sister")
 * @param style a {@link Catalog.Style} id, or a style typed in
 * @param voice a {@link Catalog.Voice} id
 * @param tone a {@link Catalog.Tone} id
 * @param tempo a {@link Catalog.Tempo} id
 * @param length a {@link Catalog.Length} id
 * @param howMet how the two met
 * @param thinkOf what {@code from} thinks of when thinking of {@code to}
 * @param facts anything else worth a line
 * @param cover what the song's cover should show; empty leaves it to Music Maker
 * @param teasing a {@link Catalog.Teasing} id: how much the song teases its recipient
 * @param avoid what the song must leave out
 * @param kind {@link #INSTRUMENTAL} for music without words, {@link #OWN} for a song whose lyrics
 *     its maker brings; anything else is a song written from the answers
 * @param title an instrumental's or a brought song's title, which its maker gives it; a written
 *     song's comes with its lyrics
 * @param feeling what an instrumental or a brought song should convey, in the maker's words
 * @param words a brought song's lyrics, as {@link LyricsWriter#typed(String)} keeps them
 */
public record SongRequest(
    String to,
    String from,
    String toSoundsLike,
    String fromSoundsLike,
    String occasion,
    String relationship,
    String style,
    String voice,
    String tone,
    String tempo,
    String length,
    String howMet,
    String thinkOf,
    String facts,
    String cover,
    String teasing,
    String avoid,
    String kind,
    String title,
    String feeling,
    String words) {

  /** The {@code kind} of music without words: no lyrics are written and nobody sings. */
  public static final String INSTRUMENTAL = "instrumental";

  /** The {@code kind} of a song sung to its maker's own lyrics: nothing is written. */
  public static final String OWN = "lyrics";

  /** Longest lyrics a maker may bring; the music server takes no more than 6000 characters. */
  static final int WORDS_MAX = 5000;

  /** Longest name kept. */
  static final int NAME_MAX = 40;

  /** Longest one-line answer kept. */
  static final int SHORT_MAX = 120;

  /** Longest free-text answer kept. */
  static final int LONG_MAX = 600;

  /** Trims and caps every answer. */
  // PMD reads a compact constructor's parameter reassignments as unused; they are the fields.
  @SuppressWarnings("PMD.UnusedAssignment")
  public SongRequest {
    to = clean(to, NAME_MAX);
    from = clean(from, NAME_MAX);
    toSoundsLike = clean(toSoundsLike, NAME_MAX);
    fromSoundsLike = clean(fromSoundsLike, NAME_MAX);
    occasion = clean(occasion, SHORT_MAX);
    relationship = clean(relationship, SHORT_MAX);
    style = clean(style, SHORT_MAX);
    voice = clean(voice, NAME_MAX).toLowerCase(Locale.ROOT);
    tone = clean(tone, NAME_MAX).toLowerCase(Locale.ROOT);
    tempo = clean(tempo, NAME_MAX).toLowerCase(Locale.ROOT);
    length = clean(length, NAME_MAX).toLowerCase(Locale.ROOT);
    howMet = clean(howMet, LONG_MAX);
    thinkOf = clean(thinkOf, LONG_MAX);
    facts = clean(facts, LONG_MAX);
    cover = clean(cover, LONG_MAX);
    teasing = clean(teasing, NAME_MAX).toLowerCase(Locale.ROOT);
    avoid = clean(avoid, LONG_MAX);
    kind = clean(kind, NAME_MAX).toLowerCase(Locale.ROOT);
    if (!INSTRUMENTAL.equals(kind) && !OWN.equals(kind)) kind = "";
    title = clean(title, ShowController.TITLE_MAX);
    feeling = clean(feeling, SHORT_MAX);
    words = OWN.equals(kind) && words != null ? LyricsWriter.typed(words) : "";
    // Each kind keeps only its own answers: the page sends whatever was typed on any path.
    if (kind.isEmpty()) {
      title = "";
      feeling = "";
    } else {
      // A brought song is sung, so it keeps its singer; its length follows from its lyrics.
      if (INSTRUMENTAL.equals(kind)) voice = "";
      else length = "";
      to = "";
      from = "";
      toSoundsLike = "";
      fromSoundsLike = "";
      occasion = "";
      relationship = "";
      tone = "";
      howMet = "";
      thinkOf = "";
      facts = "";
      teasing = "";
      avoid = "";
    }
  }

  /**
   * The answers of a song that is sung.
   *
   * @param to the first name of the person the song is for
   * @param from the first name of the person giving it
   * @param toSoundsLike how {@code to} is said
   * @param fromSoundsLike how {@code from} is said
   * @param occasion the reason for the song
   * @param relationship what {@code to} is to {@code from}
   * @param style a {@link Catalog.Style} id, or a style typed in
   * @param voice a {@link Catalog.Voice} id
   * @param tone a {@link Catalog.Tone} id
   * @param tempo a {@link Catalog.Tempo} id
   * @param length a {@link Catalog.Length} id
   * @param howMet how the two met
   * @param thinkOf what {@code from} thinks of when thinking of {@code to}
   * @param facts anything else worth a line
   * @param cover what the song's cover should show
   * @param teasing a {@link Catalog.Teasing} id
   * @param avoid what the song must leave out
   */
  // The wizard's answers, one parameter each.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SongRequest(
      final String to,
      final String from,
      final String toSoundsLike,
      final String fromSoundsLike,
      final String occasion,
      final String relationship,
      final String style,
      final String voice,
      final String tone,
      final String tempo,
      final String length,
      final String howMet,
      final String thinkOf,
      final String facts,
      final String cover,
      final String teasing,
      final String avoid) {
    this(
        to,
        from,
        toSoundsLike,
        fromSoundsLike,
        occasion,
        relationship,
        style,
        voice,
        tone,
        tempo,
        length,
        howMet,
        thinkOf,
        facts,
        cover,
        teasing,
        avoid,
        "",
        "",
        "",
        "");
  }

  /**
   * A brought song's answers: its maker's own lyrics, and how they should sound.
   *
   * @param title what the song is called
   * @param words its lyrics, as typed or pasted
   * @param feeling what it should convey
   * @param cover what its cover should show; empty leaves it to Music Maker
   * @param style a {@link Catalog.Style} id, or a style typed in
   * @param voice a {@link Catalog.Voice} id
   * @param tempo a {@link Catalog.Tempo} id
   * @return the answers
   */
  public static SongRequest own(
      final String title,
      final String words,
      final String feeling,
      final String cover,
      final String style,
      final String voice,
      final String tempo) {
    return new SongRequest(
        "", "", "", "", "", "", style, voice, "", tempo, "", "", "", "", cover, "", "", OWN, title,
        feeling, words);
  }

  /**
   * An instrumental's answers.
   *
   * @param title what the piece is called
   * @param feeling what it should convey
   * @param cover what its cover should show; empty leaves it to Music Maker
   * @param style a {@link Catalog.Style} id, or a style typed in
   * @param tempo a {@link Catalog.Tempo} id
   * @param length a {@link Catalog.Length} id
   * @return the answers
   */
  public static SongRequest instrumental(
      final String title,
      final String feeling,
      final String cover,
      final String style,
      final String tempo,
      final String length) {
    return new SongRequest(
        "",
        "",
        "",
        "",
        "",
        "",
        style,
        "",
        "",
        tempo,
        length,
        "",
        "",
        "",
        cover,
        "",
        "",
        INSTRUMENTAL,
        title,
        feeling,
        "");
  }

  /**
   * Whether this is music without words.
   *
   * @return true for an instrumental
   */
  public boolean instrumental() {
    return INSTRUMENTAL.equals(kind);
  }

  /**
   * Whether this is a song sung to lyrics its maker brought.
   *
   * @return true for a brought song
   */
  public boolean own() {
    return OWN.equals(kind);
  }

  /**
   * What is missing, if anything.
   *
   * @return a sentence for the page, or {@code null} when the song can be made
   */
  public @Nullable String problem() {
    if (instrumental()) {
      if (title.isEmpty()) return "Please give the piece a title.";
      return feeling.isEmpty() ? "Please say what feeling the music should convey." : null;
    }
    if (own()) {
      if (title.isEmpty()) return "Please give the song a title.";
      if (words.isEmpty()) return "Please write or paste the lyrics.";
      return words.length() > WORDS_MAX
          ? "Those lyrics are too long for one song. Please shorten them."
          : null;
    }
    if (to.isEmpty()) return "Please say who the song is for.";
    if (from.isEmpty()) return "Please say who the song is from.";
    return null;
  }

  /**
   * These answers with another sound, for a take that keeps the song's lyrics.
   *
   * @param newStyle a {@link Catalog.Style} id, or a style typed in; blank keeps this one's
   * @param newVoice a {@link Catalog.Voice} id; blank keeps this one's
   * @param newTempo a {@link Catalog.Tempo} id; blank keeps this one's
   * @return the answers, everything else as it was
   */
  public SongRequest sounding(
      final @Nullable String newStyle,
      final @Nullable String newVoice,
      final @Nullable String newTempo) {
    return new SongRequest(
        to,
        from,
        toSoundsLike,
        fromSoundsLike,
        occasion,
        relationship,
        or(newStyle, style),
        or(newVoice, voice),
        tone,
        or(newTempo, tempo),
        length,
        howMet,
        thinkOf,
        facts,
        cover,
        teasing,
        avoid,
        kind,
        title,
        feeling,
        words);
  }

  /**
   * A brought song's answers with the title and lyrics a take of it is sung with, so that its
   * answers stay the ones it was made from. Any other kind's answers are returned as they are.
   *
   * @param newTitle the take's title
   * @param newWords the take's lyrics
   * @return the answers
   */
  public SongRequest worded(final String newTitle, final String newWords) {
    if (!own()) return this;
    return new SongRequest(
        to,
        from,
        toSoundsLike,
        fromSoundsLike,
        occasion,
        relationship,
        style,
        voice,
        tone,
        tempo,
        length,
        howMet,
        thinkOf,
        facts,
        cover,
        teasing,
        avoid,
        kind,
        newTitle,
        feeling,
        newWords);
  }

  private static String or(final @Nullable String given, final String kept) {
    return given == null || given.isBlank() ? kept : given;
  }

  /** One line, without control characters, at most {@code max} long. */
  private static String clean(final @Nullable String value, final int max) {
    if (value == null) return "";
    final String oneLine = value.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    return oneLine.substring(0, Math.min(oneLine.length(), max)).strip();
  }
}
