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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The choices the wizard offers. The page reads them from {@code /api/choices}, and the server
 * turns the chosen ids into words for the lyric writer and tags for the music model, so both sides
 * work from one list.
 */
public final class Catalog {

  /**
   * A music style.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param tags how the music model is told to play it
   */
  public record Style(String id, String label, String tags) {}

  /**
   * The feeling of the song.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param lyrics what the lyric writer is told
   * @param tags what the music model is told
   */
  public record Tone(String id, String label, String lyrics, String tags) {}

  /**
   * How much the song teases the person it is for.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param lyrics what the lyric writer is told
   */
  public record Teasing(String id, String label, String lyrics) {}

  /**
   * How fast the song is.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param tags what the music model is told; empty leaves it to the style
   * @param bpm beats per minute; 0 leaves it to the music model
   */
  public record Tempo(String id, String label, String tags, int bpm) {}

  /**
   * How long the song is: the sections it has. A sung song's length in seconds follows from its
   * lyrics ({@link SongSound#seconds(String, int)}); an instrumental has none, and is as long as
   * {@code seconds} says.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param structure the sections the lyric writer must use, in order
   * @param seconds how long an instrumental of this length is
   */
  public record Length(String id, String label, String structure, int seconds) {}

  /**
   * Who sings.
   *
   * @param id the id the page sends
   * @param label what the page shows
   * @param tags what the music model is told
   */
  public record Voice(String id, String label, String tags) {}

  /** Occasions offered; the page also takes one typed in. */
  public static final List<String> OCCASIONS =
      List.of(
          "Birthday",
          "Anniversary",
          "Wedding",
          "Valentine's Day",
          "Mother's Day",
          "Father's Day",
          "Graduation",
          "Retirement",
          "New baby",
          "Get well soon",
          "Thank you",
          "Christmas",
          "Just because");

  /** Relationships offered ("Dana is my ..."); the page also takes one typed in. */
  public static final List<String> RELATIONSHIPS =
      List.of(
          "wife",
          "husband",
          "partner",
          "girlfriend",
          "boyfriend",
          "mom",
          "dad",
          "daughter",
          "son",
          "sister",
          "brother",
          "grandma",
          "grandpa",
          "granddaughter",
          "grandson",
          "aunt",
          "uncle",
          "niece",
          "nephew",
          "cousin",
          "best friend",
          "friend",
          "coworker",
          "boss",
          "teacher");

  /** Feelings offered for an instrumental; the page also takes one typed in. */
  public static final List<String> FEELINGS =
      List.of(
          "Calm and peaceful",
          "Joyful",
          "Triumphant",
          "Wistful",
          "Romantic",
          "Playful",
          "Mysterious",
          "Dramatic",
          "Dreamy",
          "Hopeful");

  /** Music styles offered; the page also takes one typed in, used as the tags. */
  public static final List<Style> STYLES =
      List.of(
          new Style("pop", "Pop", "modern pop, catchy hook, bright synths, punchy drums, polished"),
          new Style(
              "country", "Country", "country, acoustic guitar, pedal steel, fiddle, storytelling"),
          new Style(
              "rock", "Rock", "classic rock, electric guitars, driving drums, bass, anthemic"),
          new Style(
              "folk",
              "Acoustic folk",
              "acoustic folk, fingerpicked guitar, light percussion, intimate"),
          new Style(
              "ballad",
              "Piano ballad",
              "piano ballad, grand piano, soft strings, emotional, spacious"),
          new Style(
              "rnb",
              "R&B / soul",
              "r&b, soul, smooth groove, electric piano, warm bass, harmonies"),
          new Style(
              "hiphop",
              "Rap / hip-hop",
              "rap, hip hop, rapped vocals, rhythmic spoken flow, boom bap drums, deep bass"),
          new Style(
              "swing",
              "Jazz / swing",
              "swing jazz, big band, brass section, walking bass, crooner vocal"),
          new Style(
              "blues", "Blues", "blues, electric guitar licks, shuffle rhythm, harmonica, gritty"),
          new Style(
              "reggae", "Reggae", "reggae, offbeat guitar skank, laid-back groove, warm bass"),
          new Style(
              "gospel", "Gospel", "gospel, choir harmonies, hammond organ, hand claps, uplifting"),
          new Style(
              "synthpop",
              "80s synth-pop",
              "80s synth-pop, analog synths, gated reverb drums, retro, bright"),
          new Style(
              "disco", "Disco / funk", "disco, funk, four on the floor, slap bass, strings, horns"),
          new Style(
              "showtune",
              "Broadway show tune",
              "broadway show tune, musical theatre, orchestra, theatrical vocal"),
          new Style(
              "lullaby", "Lullaby", "lullaby, music box, soft acoustic guitar, gentle, soothing"),
          new Style(
              "punk", "Pop punk", "pop punk, fast power chords, energetic drums, shout-along"),
          new Style(
              "latin", "Latin pop", "latin pop, nylon guitar, congas, brass stabs, danceable"),
          new Style("edm", "Dance / EDM", "edm, dance pop, big synth lead, four on the floor"));

  /** Tones offered. */
  public static final List<Tone> TONES =
      List.of(
          new Tone("heartfelt", "Heartfelt", "sincere and heartfelt", "warm, heartfelt"),
          new Tone("funny", "Funny", "funny and light, with affectionate jokes", "playful, fun"),
          new Tone(
              "roast",
              "Playful roast",
              "a playful roast: teasing, never mean, ending on real affection",
              "cheeky, playful"),
          new Tone("nostalgic", "Nostalgic", "nostalgic, looking back fondly", "nostalgic"),
          new Tone("celebratory", "Celebration", "joyful and celebratory", "joyful, celebratory"),
          new Tone("romantic", "Romantic", "romantic and tender", "romantic, tender"),
          new Tone(
              "inspiring", "Inspiring", "encouraging and proud of them", "uplifting, inspiring"));

  /** How much teasing is offered, from none to a roast. */
  public static final List<Teasing> TEASINGS =
      List.of(
          new Teasing("none", "None, keep it sweet", "none at all; nothing at their expense"),
          new Teasing("little", "A little", "a little gentle teasing, nothing that could sting"),
          new Teasing(
              "plenty",
              "Plenty",
              "plenty of teasing about their quirks and habits, always clearly affectionate"),
          new Teasing(
              "roast",
              "No mercy",
              "a full roast of their quirks and habits: bold and cheeky, never cruel, never about"
                  + " looks, health or money, and ending on real affection"));

  /** Tempos offered. */
  public static final List<Tempo> TEMPOS =
      List.of(
          new Tempo("style", "Whatever suits the style", "", 0),
          new Tempo("slow", "Slow and gentle", "slow tempo, gentle", 72),
          new Tempo("medium", "Easy-going", "mid-tempo, relaxed groove", 100),
          new Tempo("upbeat", "Upbeat", "upbeat, energetic", 126));

  /** Lengths offered. */
  public static final List<Length> LENGTHS =
      List.of(
          new Length("short", "Short (about a minute)", "[Verse 1] [Chorus] [Outro]", 60),
          new Length(
              "medium",
              "Medium (about two minutes)",
              "[Verse 1] [Chorus] [Verse 2] [Chorus] [Outro]",
              120),
          new Length(
              "full",
              "Full song (about three minutes)",
              "[Verse 1] [Chorus] [Verse 2] [Chorus] [Bridge] [Chorus] [Outro]",
              180));

  /** Voices offered. */
  public static final List<Voice> VOICES =
      List.of(
          new Voice("female", "A woman's voice", "female vocal"),
          new Voice("male", "A man's voice", "male vocal"));

  private Catalog() {}

  /**
   * Everything the page offers.
   *
   * @return the lists by name, as {@code /api/choices} answers them
   */
  public static Map<String, Object> choices() {
    final Map<String, Object> all = new LinkedHashMap<>();
    all.put("occasions", OCCASIONS);
    all.put("relationships", RELATIONSHIPS);
    all.put("styles", STYLES);
    all.put("tones", TONES);
    all.put("teasings", TEASINGS);
    all.put("tempos", TEMPOS);
    all.put("lengths", LENGTHS);
    all.put("voices", VOICES);
    all.put("feelings", FEELINGS);
    return all;
  }

  /**
   * The style with this id.
   *
   * @param id a style id
   * @return the style, or empty for one typed in
   */
  public static Optional<Style> style(final String id) {
    return STYLES.stream().filter(s -> s.id().equals(id)).findFirst();
  }

  /**
   * The tone with this id.
   *
   * @param id a tone id
   * @return the tone, or the first one when unknown
   */
  public static Tone tone(final String id) {
    return TONES.stream().filter(t -> t.id().equals(id)).findFirst().orElse(TONES.get(0));
  }

  /**
   * The amount of teasing with this id.
   *
   * @param id a teasing id
   * @return it, or none when unknown
   */
  public static Teasing teasing(final String id) {
    return TEASINGS.stream().filter(t -> t.id().equals(id)).findFirst().orElse(TEASINGS.get(0));
  }

  /**
   * The tempo with this id.
   *
   * @param id a tempo id
   * @return the tempo, or "whatever suits the style" when unknown
   */
  public static Tempo tempo(final String id) {
    return TEMPOS.stream().filter(t -> t.id().equals(id)).findFirst().orElse(TEMPOS.get(0));
  }

  /**
   * The length with this id.
   *
   * @param id a length id
   * @return the length, or the short one when unknown
   */
  public static Length length(final String id) {
    return LENGTHS.stream().filter(l -> l.id().equals(id)).findFirst().orElse(LENGTHS.get(0));
  }

  /**
   * The voice with this id.
   *
   * @param id a voice id
   * @return the voice, or the first one when unknown
   */
  public static Voice voice(final String id) {
    return VOICES.stream().filter(v -> v.id().equals(id)).findFirst().orElse(VOICES.get(0));
  }
}
