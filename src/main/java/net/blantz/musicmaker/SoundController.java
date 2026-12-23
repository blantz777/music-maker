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

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Hear it sung": a few seconds of the singer singing one name, so the giver hears how it comes out
 * before a whole song is made. The singer is the music model, which reads a name its own way (a
 * spoken voice would say nothing about it), so the clip is made the way a song is: the name, or how
 * the giver wrote that it sounds, in a line or two of lyrics over a plain backing. One clip is made
 * at a time; it is not kept.
 */
@RestController
public class SoundController {

  /** A plain backing with the voice in front, so the name is easy to hear. */
  static final String STYLE =
      "pop, clear solo vocal up front, slow, sparse acoustic guitar, clean diction";

  /** The shortest clip the router makes. */
  static final int SECONDS = 12;

  /** Longest name sung. */
  static final int NAME_MAX = 40;

  private final MusicClient music;
  private final Safety safety;
  private final Semaphore turn = new Semaphore(1);

  /**
   * What to sing.
   *
   * @param name the name as spelled
   * @param soundsLike how the giver says it sounds, or blank to sing the spelling
   */
  public record Request(@Nullable String name, @Nullable String soundsLike) {}

  /**
   * Creates the controller.
   *
   * @param music plays the clip
   * @param safety checks what a visitor asks to hear sung
   */
  public SoundController(final MusicClient music, final Safety safety) {
    this.music = music;
    this.safety = safety;
  }

  /**
   * Sings a name.
   *
   * @param request the name and how it sounds
   * @return 200 the clip as MP3; 400 {@code {"error"}} without a name, or for a visitor's word that
   *     can't be sung here; 429 while another clip is being made; 502 when the singer can't be
   *     reached
   * @throws InterruptedException if the wait for the clip is interrupted
   */
  @PostMapping("/api/sounds")
  public ResponseEntity<Object> sing(@RequestBody final Request request)
      throws InterruptedException {
    final String sounds = clean(request.soundsLike());
    final String word = sounds.isEmpty() ? clean(request.name()) : sounds;
    if (word.isEmpty()) return error(HttpStatus.BAD_REQUEST, "A name is needed.");
    // A visitor's word is read before the singer sings it (cluster-build#51).
    final String unfit = safety.words(word);
    if (unfit != null) return error(HttpStatus.BAD_REQUEST, unfit);
    if (!turn.tryAcquire()) {
      return error(
          HttpStatus.TOO_MANY_REQUESTS,
          "Someone else is listening to a name right now. Try again in a minute.");
    }
    try {
      return ResponseEntity.ok()
          .contentType(MediaType.parseMediaType("audio/mpeg"))
          .body(music.compose(STYLE, lyrics(word), SECONDS, 0));
    } catch (IOException e) {
      return error(HttpStatus.BAD_GATEWAY, "The singer can't be reached right now. Try again.");
    } finally {
      turn.release();
    }
  }

  /**
   * The lines the name is sung in: on its own, and inside a sentence.
   *
   * @param word the name as it should be sung
   * @return lyrics for the music model
   */
  static String lyrics(final String word) {
    return "[Verse]\n" + word + ", " + word + "\nThis song is for " + word + "\n" + word;
  }

  /** A name's letters, digits, spaces, hyphens, apostrophes and full stops; nothing else. */
  private static String clean(final @Nullable String text) {
    if (text == null) return "";
    final String kept = text.replaceAll("[^\\p{L}\\p{N} '’.-]", "").strip();
    return kept.substring(0, Math.min(kept.length(), NAME_MAX)).strip();
  }

  private static ResponseEntity<Object> error(final HttpStatus status, final String message) {
    return ResponseEntity.status(status).body(Map.of("error", message));
  }
}
