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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import net.blantz.appcommons.Makers;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class WriteGuardTest {

  private static final String KEY = "a-browser-key-of-its-own";

  private final Makers makers = mock(Makers.class);
  private final ShowJobs shows = mock(ShowJobs.class);
  private final ShowStore store = mock(ShowStore.class);

  /** 2 writes an hour per address; 2 in the making; 100 bytes of uploads waiting. */
  private final Limits limits = new Limits(9, 2, 2, 2, 1, 7, 100);

  private final WriteGuard guard =
      new WriteGuard(new FairShare(makers, limits, () -> 0L, () -> ""), shows, store, limits);

  private static MockHttpServletRequest outside(
      final String method, final String path, final String key) {
    final MockHttpServletRequest request = new MockHttpServletRequest(method, path);
    request.addHeader("X-Forwarded-For", "203.0.113.7");
    // Through the demo address, as the reverse proxy marks it.
    request.addHeader(net.blantz.appcommons.DemoMark.HEADER, "1");
    if (!key.isEmpty()) request.addHeader(Makers.KEY_HEADER, key);
    return request;
  }

  /** The status and body the guard answered with; 200 and nothing when it let the request on. */
  private MockHttpServletResponse sent(final MockHttpServletRequest request) throws Exception {
    final MockHttpServletResponse response = new MockHttpServletResponse();
    final MockFilterChain chain = new MockFilterChain();
    guard.doFilter(request, response, chain);
    // Let through exactly when the chain saw the request.
    assertThat(chain.getRequest() != null).isEqualTo(response.getContentAsString().isEmpty());
    return response;
  }

  @Test
  void aBodyThatIsNotAnUploadAndLargerThanThePageEverSendsIsRefusedUnread() throws Exception {
    final MockHttpServletRequest large = outside("POST", "/api/gifts", KEY);
    large.setContentType("application/json");
    large.setContent(new byte[(int) WriteGuard.MAX_BODY_BYTES + 1]);
    final MockHttpServletResponse refused = sent(large);
    assertThat(refused.getStatus()).isEqualTo(413);
    assertThat(refused.getContentAsString())
        .isEqualTo("{\"error\":\"" + WriteGuard.TOO_LARGE + "\"}");
    // In pieces, without a length: nothing the page sends.
    final MockHttpServletRequest pieces = new MockHttpServletRequest("PATCH", "/api/songs/x");
    pieces.addHeader("Transfer-Encoding", "chunked");
    final MockHttpServletResponse unsized = sent(pieces);
    assertThat(unsized.getStatus()).isEqualTo(411);
    assertThat(unsized.getContentAsString())
        .isEqualTo("{\"error\":\"" + WriteGuard.NO_LENGTH + "\"}");
    // Exactly the limit, no body at all, and an upload of any size go on.
    final MockHttpServletRequest fits = new MockHttpServletRequest("POST", "/api/gifts");
    fits.setContentType("application/json");
    fits.setContent(new byte[(int) WriteGuard.MAX_BODY_BYTES]);
    final MockHttpServletRequest upload = new MockHttpServletRequest("POST", "/api/shows");
    upload.setContentType("Multipart/Form-Data; boundary=x");
    upload.setContent(new byte[(int) WriteGuard.MAX_BODY_BYTES + 1]);
    upload.addHeader("Transfer-Encoding", "chunked");
    for (final MockHttpServletRequest fine :
        List.of(fits, new MockHttpServletRequest("DELETE", "/api/songs/x"), upload)) {
      assertThat(sent(fine).getStatus()).isEqualTo(200);
    }
    // The setting decides how large.
    final WriteGuard small =
        new WriteGuard(new FairShare(makers, limits, () -> 0L, () -> ""), shows, store, limits, 10);
    final MockHttpServletRequest eleven = new MockHttpServletRequest("POST", "/api/gifts");
    eleven.setContent(new byte[11]);
    final MockHttpServletResponse response = new MockHttpServletResponse();
    small.doFilter(eleven, response, new MockFilterChain());
    assertThat(response.getStatus()).isEqualTo(413);
  }

  @Test
  void fromOutsideThingsAreMadeOnlyThroughTheDemoAddress() throws Exception {
    final MockHttpServletRequest plain = new MockHttpServletRequest("POST", "/api/songs");
    plain.addHeader("X-Forwarded-For", "203.0.113.7");
    plain.addHeader(Makers.KEY_HEADER, KEY);
    final MockHttpServletResponse refused = sent(plain);
    assertThat(refused.getStatus()).isEqualTo(403);
    assertThat(refused.getContentAsString())
        .isEqualTo("{\"error\":\"" + FairShare.DEMO_ONLY + "\"}");
    // Renaming and deleting one's own make nothing, and stay open at the plain address.
    // (This guard lets an address send two requests an hour: one is left.)
    for (final String method : List.of("PATCH")) {
      final MockHttpServletRequest own = new MockHttpServletRequest(method, "/api/songs/x");
      own.addHeader("X-Forwarded-For", "203.0.113.7");
      own.addHeader(Makers.KEY_HEADER, KEY);
      assertThat(sent(own).getStatus()).isEqualTo(200);
    }
  }

  @Test
  void aSongOrSlideshowFromOutsideNeedsTheBrowsersWork() throws Exception {
    final Limits roomy = new Limits(9, 50, 9, 9, 1, 7, 100);
    final WriteGuard strict =
        new WriteGuard(
            new FairShare(
                makers,
                roomy,
                () -> 0L,
                () -> "",
                new DemoUse(9, 4, "../demo/music/"),
                new net.blantz.appcommons.DailyBudget(null, 9, java.time.Clock.systemUTC()),
                new net.blantz.appcommons.ProofOfWork(
                    4, java.time.Duration.ofMinutes(10), java.time.Clock.systemUTC()),
                () -> true),
            shows,
            store,
            roomy);
    // A take of a kept song starts a song too.
    for (final String path : List.of("/api/songs", "/api/shows", "/api/songs/some-id/takes")) {
      final MockHttpServletResponse response = new MockHttpServletResponse();
      strict.doFilter(outside("POST", path, KEY), response, new MockFilterChain());
      assertThat(response.getStatus()).isEqualTo(403);
      assertThat(response.getContentType()).isEqualTo("application/json;charset=UTF-8");
      assertThat(response.getContentAsString())
          .isEqualTo("{\"error\":\"" + FairShare.NO_PROOF + "\"}");
    }
    // What costs the machines little asks for none, nor does the home network for anything.
    for (final MockHttpServletRequest free :
        List.of(
            outside("POST", "/api/gifts", KEY),
            outside("PUT", "/api/songs", KEY),
            outside("POST", "/api/shows/some-id/video", KEY),
            outside("DELETE", "/api/songs/x", KEY),
            new MockHttpServletRequest("POST", "/api/songs"))) {
      final MockFilterChain chain = new MockFilterChain();
      strict.doFilter(free, new MockHttpServletResponse(), chain);
      assertThat(chain.getRequest()).isNotNull();
    }
  }

  @Test
  void readingIsNeverStoppedAndNeitherIsWhatIsNotTheApi() throws Exception {
    for (final String method : List.of("GET", "HEAD", "OPTIONS")) {
      assertThat(sent(outside(method, "/api/songs", "")).getContentAsString()).isEmpty();
    }
    assertThat(sent(outside("POST", "/actuator/health", "")).getContentAsString()).isEmpty();
  }

  @Test
  void aWriteFromOutsideWithoutAKeyIsRefusedInWordsThePageShows() throws Exception {
    for (final String method : List.of("POST", "PATCH", "DELETE")) {
      final MockHttpServletResponse response = sent(outside(method, "/api/songs", ""));
      assertThat(response.getStatus()).isEqualTo(400);
      assertThat(response.getContentType()).startsWith("application/json");
      assertThat(response.getContentAsString())
          .isEqualTo("{\"error\":\"" + FairShare.NO_KEY + "\"}");
    }
  }

  @Test
  void theHomeNetworkWritesWithoutAKey() throws Exception {
    final MockHttpServletRequest direct = new MockHttpServletRequest("POST", "/api/songs");
    for (int i = 0; i < 5; i++) assertThat(sent(direct).getStatus()).isEqualTo(200);
  }

  @Test
  void oneAddressWritesOnlySoOftenAnHour() throws Exception {
    assertThat(sent(outside("POST", "/api/sounds", KEY)).getStatus()).isEqualTo(200);
    assertThat(sent(outside("DELETE", "/api/songs/x", KEY)).getStatus()).isEqualTo(200);
    final MockHttpServletResponse third = sent(outside("POST", "/api/gifts", KEY));
    assertThat(third.getStatus()).isEqualTo(429);
    assertThat(third.getContentAsString())
        .isEqualTo("{\"error\":\"" + FairShare.TOO_MANY_WRITES + "\"}");
  }

  @Test
  void anUploadIsNotReadWhenTooManyWaitOnDisk() throws Exception {
    when(store.waitingBytes()).thenReturn(99L);
    assertThat(sent(outside("POST", "/api/shows", KEY)).getStatus()).isEqualTo(200);
    when(store.waitingBytes()).thenReturn(100L);
    final MockHttpServletResponse full = sent(outside("POST", "/api/shows", KEY));
    assertThat(full.getStatus()).isEqualTo(429);
    assertThat(full.getContentAsString()).isEqualTo("{\"error\":\"" + WriteGuard.NO_ROOM + "\"}");
  }

  @Test
  void anUploadIsNotReadWhenTooManySlideshowsAreInTheMaking() throws Exception {
    when(shows.unfinished()).thenReturn(List.of("a", "b"));
    final MockHttpServletResponse busy = sent(outside("POST", "/api/shows", KEY));
    assertThat(busy.getStatus()).isEqualTo(429);
    assertThat(busy.getContentAsString()).isEqualTo("{\"error\":\"" + FairShare.BUSY + "\"}");
  }

  @Test
  void onlyANewSlideshowIsHeldToTheRoomForUploads() throws Exception {
    when(store.waitingBytes()).thenReturn(1000L);
    when(shows.unfinished()).thenReturn(List.of("a", "b"));
    // A slideshow's MP4, and a song, upload nothing.
    assertThat(sent(outside("POST", "/api/shows/some-id/video", KEY)).getStatus()).isEqualTo(200);
    assertThat(sent(outside("POST", "/api/songs", KEY)).getStatus()).isEqualTo(200);
  }

  @Test
  void aReportIsTakenFromOutsideAtThePlainAddress() throws Exception {
    // Anyone may report what they see, wherever they see it: a report makes nothing.
    for (final String path : List.of("/api/songs/x/report", "/music/api/shows/x/report")) {
      final MockHttpServletRequest report = new MockHttpServletRequest("POST", path);
      report.addHeader("X-Forwarded-For", "203.0.113.7");
      report.addHeader(Makers.KEY_HEADER, KEY);
      assertThat(sent(report).getStatus()).isEqualTo(200);
    }
  }
}
