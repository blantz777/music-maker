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
import net.blantz.appcommons.ArtPainter;
import org.springframework.stereotype.Service;

/**
 * Has the router paint a picture: {@code POST /v1/images/art} with what to paint, answered with the
 * PNG once it is made. A slide (Z-Image Turbo) takes under a minute; a cover (Qwen-Image, which
 * letters the title properly) takes five to six. The art server behind the router paints one
 * picture at a time, so a picture may wait for the ones asked for before it.
 */
@Service
public class ArtClient {

  /** What kind of picture, which decides the model. */
  public enum Kind {
    /** A slideshow picture, 16:9. */
    SLIDE("slide", 1280, 720),
    /** A song's cover, square, with its title lettered on it. */
    COVER("cover", 1024, 1024);

    private final String id;
    private final int width;
    private final int height;

    Kind(final String id, final int width, final int height) {
      this.id = id;
      this.width = width;
      this.height = height;
    }
  }

  private final ArtPainter painter;

  /**
   * Creates the client.
   *
   * @param props where the router's art endpoint is
   */
  public ArtClient(final MusicMakerProperties props) {
    this.painter = new ArtPainter(props.artUrl(), Duration.ofSeconds(props.artTimeoutSeconds()));
  }

  /**
   * Paints a picture.
   *
   * @param kind a slide or a cover
   * @param prompt what it shows
   * @return the picture as PNG
   * @throws IOException if the router can't be reached, has no picture, or takes too long
   * @throws InterruptedException if the wait is interrupted
   */
  public byte[] paint(final Kind kind, final String prompt)
      throws IOException, InterruptedException {
    return painter.paint(ArtPainter.Picture.of(kind.id, prompt, kind.width, kind.height));
  }
}
