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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;
import net.blantz.appcommons.GuardedFetcher;
import org.junit.jupiter.api.Test;

class AppleMusicTest {

  private final GuardedFetcher fetcher = mock(GuardedFetcher.class);

  private static byte[] json(final String body) {
    return body.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void onlyAppleAddressesAreAppleLinks() {
    assertThat(AppleMusic.is("https://music.apple.com/us/album/x/1?i=2")).isTrue();
    assertThat(AppleMusic.is(" https://itunes.apple.com/us/song/x/2 ")).isTrue();
    assertThat(AppleMusic.is("https://example.com/music.apple.com")).isFalse();
    assertThat(AppleMusic.is("https://evil-music.apple.com.example.com/a")).isFalse();
    assertThat(AppleMusic.is("not a link")).isFalse();
    assertThat(AppleMusic.is("/relative")).isFalse();
  }

  @Test
  void aSongOfAnAlbumPageIsLookedUpInItsStorefront() throws Exception {
    when(fetcher.bytes(any()))
        .thenReturn(
            json(
                "{\"results\":[{\"previewUrl\":\"https://audio.example/p.m4a\","
                    + "\"trackName\":\"Hey\",\"artistName\":\"Them\"}]}"));
    final AppleMusic.Track track =
        AppleMusic.find("https://music.apple.com/gb/album/hey/100200?i=300400", fetcher);
    assertThat(track.previewUrl()).isEqualTo("https://audio.example/p.m4a");
    assertThat(track.title()).isEqualTo("Hey - Them");
    verify(fetcher).bytes(eq("https://itunes.apple.com/lookup?entity=song&id=300400&country=gb"));
  }

  @Test
  void aSongPageAndAMissingArtistAreRead() throws Exception {
    when(fetcher.bytes(any()))
        .thenReturn(
            json("{\"results\":[{\"previewUrl\":\"https://a/p\",\"trackName\":\"Solo\"}]}"));
    final AppleMusic.Track track =
        AppleMusic.find("https://music.apple.com/song/solo/555666", fetcher);
    assertThat(track.title()).isEqualTo("Solo");
    verify(fetcher).bytes(eq("https://itunes.apple.com/lookup?entity=song&id=555666&country=us"));
  }

  @Test
  void onlyANumberAfterIEqualsNamesASong() {
    for (final String link :
        List.of(
            "https://music.apple.com/us/album/x/1234567?i=abcde",
            "https://music.apple.com/us/album/x/1234567?ab123456",
            "mailto:someone")) {
      assertThatThrownBy(() -> AppleMusic.find(link, fetcher))
          .isInstanceOf(GuardedFetcher.Refused.class)
          .hasMessageContaining("one song");
    }
  }

  @Test
  void anAddressWithoutAStorefrontIsLookedUpInTheUnitedStates() throws Exception {
    when(fetcher.bytes(any()))
        .thenReturn(json("{\"results\":[{\"previewUrl\":\"https://a/p\",\"trackName\":\"S\"}]}"));
    AppleMusic.find("https://music.apple.com?i=300400", fetcher);
    verify(fetcher).bytes(eq("https://itunes.apple.com/lookup?entity=song&id=300400&country=us"));
  }

  @Test
  void anAlbumLinkIsRefused() {
    assertThatThrownBy(() -> AppleMusic.find("https://music.apple.com/us/album/x/1234567", fetcher))
        .isInstanceOf(GuardedFetcher.Refused.class)
        .hasMessageContaining("one song");
    assertThatThrownBy(() -> AppleMusic.find("https://music.apple.com/us/album/x?i=abc", fetcher))
        .isInstanceOf(GuardedFetcher.Refused.class);
    assertThatThrownBy(() -> AppleMusic.find("https://music.apple.com/song/x/abc", fetcher))
        .isInstanceOf(GuardedFetcher.Refused.class);
  }

  @Test
  void noPreviewOrNoAnswerIsSaid() throws Exception {
    when(fetcher.bytes(any())).thenReturn(json("{\"results\":[]}"));
    assertThatThrownBy(
            () -> AppleMusic.find("https://music.apple.com/us/album/x/1?i=2222", fetcher))
        .hasMessageContaining("no preview");
    when(fetcher.bytes(any())).thenReturn(json("not json"));
    assertThatThrownBy(
            () -> AppleMusic.find("https://music.apple.com/us/album/x/1?i=2222", fetcher))
        .hasMessageContaining("didn’t answer");
  }

  @Test
  void aBrokenLinkIsRefused() {
    assertThatThrownBy(() -> AppleMusic.find("http://[bad", fetcher))
        .isInstanceOf(GuardedFetcher.Refused.class);
  }
}
