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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import net.blantz.appcommons.GuardedFetcher;
import org.jspecify.annotations.Nullable;

/**
 * A link to a song on Apple Music, turned into the 30-second preview Apple publishes for it.
 *
 * <p>The song itself is protected and cannot be downloaded; the preview is what Apple's public
 * lookup (the iTunes Search API) offers for everyone. The page's link is read for the song's id,
 * the lookup is asked for it, and the preview it names is what the slideshow plays.
 */
final class AppleMusic {

  /** The song a link names. */
  record Track(String previewUrl, String title) {}

  private static final String LOOKUP = "https://itunes.apple.com/lookup?entity=song&id=";
  private static final Pattern ID = Pattern.compile("\\d{4,}");
  private static final Pattern STOREFRONT = Pattern.compile("[a-z]{2}");
  private static final ObjectMapper JSON = new ObjectMapper();

  private AppleMusic() {}

  /**
   * Whether a link is on Apple Music.
   *
   * @param link what the visitor gave
   * @return true for a {@code music.apple.com} or {@code itunes.apple.com} address
   */
  static boolean is(final String link) {
    final URI uri = parse(link);
    if (uri == null || uri.getHost() == null) return false;
    final String host = uri.getHost().toLowerCase(Locale.ROOT);
    return "music.apple.com".equals(host) || "itunes.apple.com".equals(host);
  }

  /**
   * Finds a song's preview.
   *
   * @param link an Apple Music link to one song ({@code ...?i=123} on an album page, or {@code
   *     /song/name/123})
   * @param fetcher what makes the lookup request
   * @return the preview and the song's name
   * @throws GuardedFetcher.Refused with a sentence for the page when there is no preview to be had
   */
  static Track find(final String link, final GuardedFetcher fetcher) throws GuardedFetcher.Refused {
    final URI uri = parse(link);
    if (uri == null) throw new GuardedFetcher.Refused("That isn’t an Apple Music link.");
    final Optional<String> id = songId(uri);
    if (id.isEmpty()) {
      throw new GuardedFetcher.Refused(
          "That Apple Music link isn’t to one song. Open the song and copy its link.");
    }
    final String url = LOOKUP + id.get() + "&country=" + storefront(uri);
    final JsonNode first;
    try {
      first = JSON.readTree(fetcher.bytes(url)).path("results").path(0);
    } catch (IOException e) {
      throw new GuardedFetcher.Refused("Apple Music didn’t answer. Please try again.", e);
    }
    final String preview = first.path("previewUrl").asText("");
    if (preview.isEmpty()) {
      throw new GuardedFetcher.Refused("Apple Music has no preview for that song.");
    }
    final String name = first.path("trackName").asText("").strip();
    final String artist = first.path("artistName").asText("").strip();
    return new Track(preview, artist.isEmpty() ? name : name + " - " + artist);
  }

  private static Optional<String> songId(final URI uri) {
    final String query = uri.getRawQuery();
    if (query != null) {
      for (final String pair : query.split("&", -1)) {
        if (pair.startsWith("i=") && ID.matcher(pair.substring(2)).matches()) {
          return Optional.of(pair.substring(2));
        }
      }
    }
    final String[] parts = parts(uri);
    final String last = parts.length == 0 ? "" : parts[parts.length - 1];
    if (List.of(parts).contains("song") && ID.matcher(last).matches()) return Optional.of(last);
    return Optional.empty();
  }

  /** The country in the address ({@code /us/album/...}); the preview is the same in any. */
  private static String storefront(final URI uri) {
    final String[] parts = parts(uri);
    return parts.length > 1 && STOREFRONT.matcher(parts[1]).matches() ? parts[1] : "us";
  }

  /** The address's path, piece by piece; none for an address without one ({@code mailto:}). */
  private static String[] parts(final URI uri) {
    return uri.getPath() == null ? new String[0] : uri.getPath().split("/", -1);
  }

  private static @Nullable URI parse(final String link) {
    try {
      return URI.create(link.strip());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
