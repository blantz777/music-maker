package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lantz.appcommons.Makers;
import java.util.List;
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
}
