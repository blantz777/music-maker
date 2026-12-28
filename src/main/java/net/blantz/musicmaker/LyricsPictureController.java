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
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** A song's lyrics as a picture to print: {@code GET /api/songs/{id}/lyrics/{kind}}. */
@RestController
public class LyricsPictureController {

  private final SongStore store;
  private final Safety safety;

  /**
   * Creates the controller.
   *
   * @param store the kept songs
   * @param safety knows which songs were reported
   */
  public LyricsPictureController(final SongStore store, final Safety safety) {
    this.store = store;
    this.safety = safety;
  }

  /**
   * A kept song's lyrics set in a shape, drawn when asked for.
   *
   * @param id the song's id
   * @param kind {@code heart} or {@code spiral}
   * @return the PNG, named after the song; 404 if there is no such song or shape, the song is
   *     reported, or it is an instrumental
   * @throws IOException if the picture can't be written
   */
  @GetMapping("/api/songs/{id}/lyrics/{kind}")
  public ResponseEntity<byte[]> picture(
      @PathVariable final String id, @PathVariable final String kind) throws IOException {
    final Optional<LyricsPicture.Kind> shape = shape(kind);
    // An instrumental has no lyrics to draw.
    final Optional<Song> song =
        store.find(id).filter(s -> safety.shown(id) && !s.lyrics().isBlank());
    if (shape.isEmpty() || song.isEmpty()) return ResponseEntity.notFound().build();
    final String title = song.get().title();
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        // Not for long: a renamed song's picture has another title under it.
        .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)))
        .header(
            HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + fileName(title, kind) + "\"")
        .body(LyricsPicture.png(shape.get(), song.get().lyrics(), title));
  }

  /** The shape of that name, if there is one. */
  static Optional<LyricsPicture.Kind> shape(final String name) {
    for (final LyricsPicture.Kind kind : LyricsPicture.Kind.values()) {
      if (kind.name().toLowerCase(Locale.ROOT).equals(name)) return Optional.of(kind);
    }
    return Optional.empty();
  }

  /** "Happy Birthday Dana heart.png": the title without anything a file name can't hold. */
  static String fileName(final String title, final String kind) {
    final String clean = title.replaceAll("[^\\p{L}\\p{N} '-]", "").strip();
    return (clean.isEmpty() ? "song" : clean) + " " + kind + ".png";
  }
}
