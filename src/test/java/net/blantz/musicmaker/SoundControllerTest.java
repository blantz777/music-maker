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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class SoundControllerTest {

  private static final byte[] MP3 = {1, 2, 3};

  private final MusicClient music = mock(MusicClient.class);
  private final net.blantz.appcommons.Makers makers = mock(net.blantz.appcommons.Makers.class);
  private final net.blantz.appcommons.SafetyCheck reader =
      mock(net.blantz.appcommons.SafetyCheck.class);
  private final SoundController controller =
      new SoundController(music, Songs.safety(null, reader, makers));

  private ResponseEntity<Object> sing(final String name, final String soundsLike) throws Exception {
    return controller.sing(new SoundController.Request(name, soundsLike));
  }

  @Test
  void aNameIsSungAsSpelled() throws Exception {
    when(music.compose(any(), any(), anyInt(), anyInt())).thenReturn(MP3);
    final ResponseEntity<Object> res = sing(" Dana ", " ");
    assertThat(res.getStatusCode().value()).isEqualTo(200);
    assertThat(res.getHeaders().getContentType()).hasToString("audio/mpeg");
    assertThat(res.getBody()).isEqualTo(MP3);
    verify(music)
        .compose(
            SoundController.STYLE,
            "[Verse]\nDana, Dana\nThis song is for Dana\nDana",
            SoundController.SECONDS,
            0);
  }

  @Test
  void howItSoundsIsSungInsteadOfTheSpelling() throws Exception {
    when(music.compose(any(), any(), anyInt(), anyInt())).thenReturn(MP3);
    sing("Siobhan", "shiv-AWN");
    verify(music)
        .compose(
            any(),
            org.mockito.ArgumentMatchers.eq(SoundController.lyrics("shiv-AWN")),
            anyInt(),
            anyInt());
    sing(null, "Zoë O’Neil Jr.");
    verify(music)
        .compose(
            any(),
            org.mockito.ArgumentMatchers.eq(SoundController.lyrics("Zoë O’Neil Jr.")),
            anyInt(),
            anyInt());
  }

  @Test
  void onlyANamesCharactersAreSungAndNotTooManyOfThem() throws Exception {
    when(music.compose(any(), any(), anyInt(), anyInt())).thenReturn(MP3);
    sing("[Chorus]\nDana <b>", null);
    verify(music)
        .compose(
            any(),
            org.mockito.ArgumentMatchers.eq(SoundController.lyrics("ChorusDana b")),
            anyInt(),
            anyInt());
    sing("a".repeat(39) + " bcd", null);
    verify(music)
        .compose(
            any(),
            org.mockito.ArgumentMatchers.eq(SoundController.lyrics("a".repeat(39))),
            anyInt(),
            anyInt());
    sing("a".repeat(40), null);
    verify(music)
        .compose(
            any(),
            org.mockito.ArgumentMatchers.eq(SoundController.lyrics("a".repeat(40))),
            anyInt(),
            anyInt());
  }

  @Test
  void withoutANameNothingIsSung() throws Exception {
    for (final String name : new String[] {null, "", "  ", "[]\n"}) {
      final ResponseEntity<Object> res = sing(name, null);
      assertThat(res.getStatusCode().value()).isEqualTo(400);
      assertThat(res.getBody()).isEqualTo(Map.of("error", "A name is needed."));
    }
    verify(music, never()).compose(any(), any(), anyInt(), anyInt());
  }

  @Test
  void aSingerThatCantBeReachedIsSaidAndTheNextOneGetsATurn() throws Exception {
    when(music.compose(any(), any(), anyInt(), anyInt()))
        .thenThrow(new IOException("down"))
        .thenReturn(MP3);
    final ResponseEntity<Object> res = sing("Dana", null);
    assertThat(res.getStatusCode().value()).isEqualTo(502);
    assertThat(res.getBody())
        .isEqualTo(Map.of("error", "The singer can't be reached right now. Try again."));
    assertThat(sing("Dana", null).getStatusCode().value()).isEqualTo(200);
  }

  @Test
  void oneClipIsMadeAtATime() throws Exception {
    final CountDownLatch singing = new CountDownLatch(1);
    final CountDownLatch done = new CountDownLatch(1);
    when(music.compose(any(), any(), anyInt(), anyInt()))
        .thenAnswer(
            call -> {
              singing.countDown();
              done.await(5, TimeUnit.SECONDS);
              return MP3;
            });
    final Thread first =
        new Thread(
            () -> {
              try {
                sing("Dana", null);
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
            });
    first.start();
    assertThat(singing.await(5, TimeUnit.SECONDS)).isTrue();
    final ResponseEntity<Object> second = sing("Sam", null);
    assertThat(second.getStatusCode().value()).isEqualTo(429);
    assertThat(second.getBody())
        .isEqualTo(
            Map.of(
                "error", "Someone else is listening to a name right now. Try again in a minute."));
    done.countDown();
    first.join(5000);
    assertThat(sing("Sam", null).getStatusCode().value()).isEqualTo(200);
  }

  @Test
  void whatAVisitorAsksToHearIsReadBeforeItIsSung() throws Exception {
    when(makers.visiting()).thenReturn(true);
    when(music.compose(any(), any(), anyInt(), anyInt())).thenReturn(MP3);
    when(reader.words(any(String[].class)))
        .thenReturn(
            new net.blantz.appcommons.SafetyCheck.Verdict(
                net.blantz.appcommons.SafetyCheck.State.REFUSED, java.util.List.of("hate"), "n"));
    final ResponseEntity<Object> refused = sing("Siobhan", " shiv-AWN ");
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    // The word that would be sung: how it sounds when that is written, else the name.
    verify(reader).words("shiv-AWN");
    verify(music, never()).compose(any(), any(), anyInt(), anyInt());
    when(reader.words(any(String[].class)))
        .thenReturn(
            new net.blantz.appcommons.SafetyCheck.Verdict(
                net.blantz.appcommons.SafetyCheck.State.OK, java.util.List.of(), ""));
    assertThat(sing("Dana", null).getStatusCode().value()).isEqualTo(200);
    verify(reader).words("Dana");
    // A refusal held no turn: the next clip was made.
    verify(music).compose(any(), any(), anyInt(), anyInt());
  }

  @Test
  void theHomeNetworksNamesAreSungUnread() throws Exception {
    when(music.compose(any(), any(), anyInt(), anyInt())).thenReturn(MP3);
    assertThat(sing("Dana", null).getStatusCode().value()).isEqualTo(200);
    org.mockito.Mockito.verifyNoInteractions(reader);
  }
}
