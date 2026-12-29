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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Writes a song's lyrics from the wizard's answers, with the cluster's strong model, asked directly
 * through the router's Ollama gateway ({@link OllamaChat} says why not through the router's chat
 * routes). The prompt asks for singable lines built from the given facts only.
 */
@Service
public class LyricsWriter {

  /** What the model is told about the job, whatever the song. */
  static final String SYSTEM =
      """
      You write lyrics for short personalized songs. A music model will sing exactly what you write.
      Rules:
      - Write for the ear: short lines of 6 to 10 syllables, a steady meter, and simple end rhymes.
      - Use only the facts given. Never invent names, places, dates, pets or events.
      - The singer is the person giving the song, singing in the first person to the recipient.
      - Say the recipient's first name in the first verse and in the chorus.
      - The chorus is the hook: easy to sing, and word for word the same every time it appears.
      - Work in the concrete details you are given. Specific beats generic.
      - Tease the recipient only as much as the request says, and only about the facts given.
      - When the request lists things to leave out, never mention them or hint at them.
      - Plain words only: no digits (spell numbers out), no abbreviations, no emoji, no parentheses,
        no stage directions, no quotation marks.
      - Use exactly the section tags given, in the given order, each alone on its own line.
        Verses, choruses and the bridge have four lines each; the outro has two.
      Answer with the title on the first line as "Title: ...", then a blank line, then the lyrics.
      Nothing else: no notes before or after, and no blank lines inside a section.
      """;

  /** Repeated at the end of each request: the model follows the last thing it reads best. */
  static final String FORMAT =
      "Start your answer with the line \"Title: \" and a short title for the song, then the lyrics.";

  /** How often the model is asked before giving up; it now and then answers without sections. */
  static final int ATTEMPTS = 2;

  /** Lines kept per verse, chorus or bridge; the model sometimes writes more than it is asked. */
  static final int SECTION_LINES = 4;

  /** Lines kept in the outro. */
  static final int OUTRO_LINES = 2;

  /** Sung lines kept of lyrics a maker typed, and the longest of them. */
  static final int TYPED_LINES = 80;

  static final int TYPED_LINE_MAX = 120;

  private static final Pattern TITLE = Pattern.compile("(?im)^\\W*title\\W*:\\s*(.+?)\\s*$");

  /** A section heading however the model wrote it: [Verse 1], (Chorus), Bridge:, Outro. */
  private static final Pattern TAG =
      Pattern.compile(
          "(?i)^[\\[(]?\\s*((?:intro|verse|pre-chorus|chorus|bridge|outro)(?: ?\\d)?)\\s*[\\])]?:?$");

  private static final Logger log = LoggerFactory.getLogger(LyricsWriter.class);

  private final MusicMakerProperties props;
  private final CloudChatProvider provider;

  /**
   * Creates the writer.
   *
   * @param props where the lyrics model is
   * @param mapper the shared Jackson mapper
   */
  @Autowired
  public LyricsWriter(final MusicMakerProperties props, final ObjectMapper mapper) {
    this(
        props,
        new OllamaChat(
            props.lyricsGatewayUrl(),
            props.lyricsNumCtx(),
            props.lyricsThink(),
            Duration.ofSeconds(props.lyricsTimeoutSeconds()),
            new CloudHttp(mapper)));
  }

  LyricsWriter(final MusicMakerProperties props, final CloudChatProvider provider) {
    this.props = props;
    this.provider = provider;
  }

  /**
   * Writes the lyrics.
   *
   * @param song the wizard's answers
   * @return the title and lyrics
   * @throws RuntimeException if the model can't be reached or answers with no lyrics
   */
  public Lyrics write(final SongRequest song) {
    for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
      final CloudChatRequest request =
          CloudChatRequest.of(props.lyricsModel(), SYSTEM, List.of(), prompt(song))
              .withMaxTokens(props.lyricsMaxTokens());
      final Lyrics lyrics = parse(provider.answer(request), song);
      if (!lyrics.text().isEmpty()) return lyrics;
      log.warn("LyricsWriter: attempt {} had no sections", attempt);
    }
    throw new IllegalStateException("lyrics: the model wrote none");
  }

  /** The request for one song: who, why, how it should feel, and the sections to write. */
  static String prompt(final SongRequest song) {
    final Catalog.Tone tone = Catalog.tone(song.tone());
    final StringBuilder out = new StringBuilder(600);
    out.append("Song for: ").append(song.to()).append("\nFrom: ").append(song.from());
    line(out, "Relationship: " + song.to() + " is " + song.from() + "'s ", song.relationship());
    line(out, "Occasion: ", song.occasion());
    line(out, "Tone: ", tone.lyrics());
    // A song asked for before the question existed has no answer: the tone alone decides.
    line(
        out, "Teasing: ", song.teasing().isEmpty() ? "" : Catalog.teasing(song.teasing()).lyrics());
    line(
        out,
        "Music style: ",
        Catalog.style(song.style()).map(Catalog.Style::label).orElse(song.style()));
    line(out, "How they met: ", song.howMet());
    line(
        out,
        "What " + song.from() + " thinks of when thinking of " + song.to() + ": ",
        song.thinkOf());
    line(out, "Other facts: ", song.facts());
    line(out, "Leave out entirely: ", song.avoid());
    out.append("\n\nSections, in this order: ")
        .append(Catalog.length(song.length()).structure())
        .append("\n\n")
        .append(FORMAT);
    return out.toString();
  }

  private static void line(final StringBuilder out, final String label, final String value) {
    if (!value.isEmpty()) out.append('\n').append(label).append(value);
  }

  /**
   * Reads the model's answer: a title line, then the lyrics. Markdown marks, quotation marks and
   * anything before the first section are dropped, typographic hyphens and dashes become plain
   * ones, section headings are written as {@code [Verse 1]} however the model wrote them, and lines
   * past a section's limit are dropped so the song keeps its length; a missing title becomes "A
   * Song for ...".
   */
  static Lyrics parse(final String answer, final SongRequest song) {
    final String plain = plain(answer);
    final Matcher m = TITLE.matcher(plain);
    // No longer than a title a maker may type: the model has been known to run on.
    final String title =
        m.find()
            ? ShowController.clean(m.group(1), ShowController.TITLE_MAX)
            : "A Song for " + song.to();
    final List<String> lines = new ArrayList<>();
    int room = 0;
    for (final String raw : plain.lines().toList()) {
      final String line = raw.strip();
      final Matcher tag = TAG.matcher(line);
      if (tag.matches()) {
        final String name = capitalized(tag.group(1));
        if (!lines.isEmpty()) lines.add("");
        lines.add("[" + name + "]");
        room = name.startsWith("Outro") ? OUTRO_LINES : SECTION_LINES;
      } else if (room > 0 && !line.isEmpty()) {
        lines.add(line);
        room--;
      }
    }
    return new Lyrics(title, String.join("\n", lines));
  }

  /**
   * Lyrics a maker typed or changed, as the music model takes them: the same plain marks as written
   * lyrics, section headings as {@code [Verse 1]}, a blank line before each section, and a first
   * section named when the maker gave none. Unlike written lyrics a section may have any number of
   * lines; only the whole is capped.
   *
   * @param text what was typed
   * @return the lyrics, or the empty string when there is no line to sing
   */
  public static String typed(final String text) {
    final List<String> lines = new ArrayList<>();
    int sung = 0;
    for (final String raw : plain(text).lines().toList()) {
      final String whole = raw.replaceAll("\\p{Cntrl}", " ").strip();
      final String line = whole.substring(0, Math.min(whole.length(), TYPED_LINE_MAX)).strip();
      final Matcher tag = TAG.matcher(line);
      if (tag.matches()) {
        if (!lines.isEmpty()) lines.add("");
        lines.add("[" + capitalized(tag.group(1)) + "]");
      } else if (!line.isEmpty() && sung < TYPED_LINES) {
        if (lines.isEmpty()) lines.add("[Verse 1]");
        lines.add(line);
        sung++;
      }
    }
    return sung == 0 ? "" : String.join("\n", lines);
  }

  /** Without markdown and quotation marks, and with plain hyphens, commas and apostrophes. */
  private static String plain(final String text) {
    return text.replaceAll("[*#`\"\u201C\u201D]", "")
        .replaceAll("[\u2010\u2011]", "-")
        .replaceAll("\\s*[\u2013\u2014\u2026]\\s*", ", ")
        .replaceAll("[\u2018\u2019]", "'");
  }

  private static String capitalized(final String words) {
    return words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
  }
}
