package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lantz.appcommons.Makers;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class FairShareTest {

  private static final long HOUR = 3_600_000L;

  private final Makers makers = mock(Makers.class);
  private final AtomicLong now = new AtomicLong();
  private final AtomicReference<String> address = new AtomicReference<>("203.0.113.7");

  /** 2 starts and 3 writes an hour per address; 3 in the making, 2 of them one maker's; 1 film. */
  private final FairShare gate =
      new FairShare(makers, new Limits(2, 3, 3, 2, 1, 7, 100), now::get, address::get);

  private static Makers.Visitor outside(final String key) {
    return new Makers.Visitor(key, "", false);
  }

  @AfterEach
  void noRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void aWriteFromOutsideNeedsAKeyAndTheHomeNetworkNeedsNone() {
    assertThat(gate.entry(outside(""), "a")).isEqualTo(FairShare.NO_KEY);
    assertThat(gate.entry(outside("k".repeat(20)), "a")).isNull();
    assertThat(gate.entry(new Makers.Visitor("", "", true), "a")).isNull();
  }

  @Test
  void oneAddressSendsOnlySoManyWritesAnHourWhateverKeysItSends() {
    for (int i = 0; i < 3; i++)
      assertThat(gate.entry(outside("key-number-" + i + "-xxxx"), "a")).isNull();
    assertThat(gate.entry(outside("another-key-altogether"), "a"))
        .isEqualTo(FairShare.TOO_MANY_WRITES);
    // Another address has its own share, a request without a key uses none of anyone's, and the
    // home network is never counted.
    assertThat(gate.entry(outside("another-key-altogether"), "b")).isNull();
    assertThat(gate.entry(outside(""), "c")).isEqualTo(FairShare.NO_KEY);
    for (int i = 0; i < 5; i++)
      assertThat(gate.entry(new Makers.Visitor("", "", true), "c")).isNull();
    for (int i = 0; i < 3; i++) assertThat(gate.entry(outside("k".repeat(20)), "c")).isNull();
    // An hour on, the first address may again.
    now.set(HOUR);
    assertThat(gate.entry(outside("another-key-altogether"), "a")).isNull();
  }

  @Test
  void onlySoManyAreInTheMakingAtOnce() {
    assertThat(gate.busy(List.of())).isNull();
    assertThat(gate.busy(List.of("a", "b"))).isNull();
    assertThat(gate.busy(List.of("a", "b", "c"))).isEqualTo(FairShare.BUSY);
    // The home network is held to this too: it protects the machines.
    when(makers.admin()).thenReturn(true);
    assertThat(gate.busy(List.of("a", "b", "c"))).isEqualTo(FairShare.BUSY);
  }

  @Test
  void onlySoManyOfThoseAreOneMakersButTheHomeNetworksAreNotCounted() {
    when(makers.own("a")).thenReturn(true);
    when(makers.own("b")).thenReturn(true);
    assertThat(gate.busy(List.of("a"))).isNull();
    assertThat(gate.busy(List.of("a", "x"))).isNull();
    assertThat(gate.busy(List.of("a", "b"))).isEqualTo(FairShare.YOURS);
    when(makers.admin()).thenReturn(true);
    assertThat(gate.busy(List.of("a", "b"))).isNull();
  }

  @Test
  void oneAddressStartsOnlySoManyAnHour() {
    assertThat(gate.start(List.of(), 0, 10)).isNull();
    assertThat(gate.start(List.of(), 0, 10)).isNull();
    assertThat(gate.start(List.of(), 0, 10)).isEqualTo(FairShare.TOO_MANY);
    address.set("198.51.100.9");
    assertThat(gate.start(List.of(), 0, 10)).isNull();
    address.set("203.0.113.7");
    now.set(HOUR - 1);
    assertThat(gate.start(List.of(), 0, 10)).isEqualTo(FairShare.TOO_MANY);
    now.set(HOUR);
    assertThat(gate.start(List.of(), 0, 10)).isNull();
  }

  @Test
  void theHomeNetworkStartsAsManyAsItLikes() {
    when(makers.admin()).thenReturn(true);
    for (int i = 0; i < 5; i++) assertThat(gate.start(List.of(), 0, 10)).isNull();
    // And used none of the address's share.
    when(makers.admin()).thenReturn(false);
    assertThat(gate.start(List.of(), 0, 10)).isNull();
  }

  @Test
  void nothingIsStartedOnceAsManyAsAreKeptAreKept() {
    assertThat(gate.start(List.of(), 9, 10)).isNull();
    assertThat(gate.start(List.of(), 10, 10)).isEqualTo(FairShare.FULL);
    assertThat(gate.start(List.of(), 11, 10)).isEqualTo(FairShare.FULL);
    when(makers.admin()).thenReturn(true);
    assertThat(gate.start(List.of(), 10, 10)).isEqualTo(FairShare.FULL);
  }

  @Test
  void aStartRefusedForAnotherReasonCostsTheAddressNothing() {
    when(makers.own("a")).thenReturn(true);
    when(makers.own("b")).thenReturn(true);
    for (int i = 0; i < 4; i++) {
      assertThat(gate.start(List.of("x", "y", "z"), 0, 10)).isEqualTo(FairShare.BUSY);
      assertThat(gate.start(List.of("a", "b"), 0, 10)).isEqualTo(FairShare.YOURS);
      assertThat(gate.start(List.of(), 10, 10)).isEqualTo(FairShare.FULL);
    }
    assertThat(gate.start(List.of(), 0, 10)).isNull();
    assertThat(gate.start(List.of(), 0, 10)).isNull();
    assertThat(gate.start(List.of(), 0, 10)).isEqualTo(FairShare.TOO_MANY);
  }

  @Test
  void onlySoManyFilmsWaitAndSoManyGiftsAreKept() {
    assertThat(gate.film(0)).isNull();
    assertThat(gate.film(1)).isEqualTo(FairShare.BUSY);
    assertThat(gate.film(2)).isEqualTo(FairShare.BUSY);
    assertThat(gate.gifts()).isEqualTo(7);
  }

  @Test
  void theAddressIsTheOneTheProxySawAndNoneOutsideARequest() {
    assertThat(FairShare.caller()).isEmpty();
    final MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRemoteAddr("10.0.0.9");
    request.addHeader("X-Forwarded-For", "1.2.3.4, 203.0.113.7");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    assertThat(FairShare.caller()).isEqualTo("203.0.113.7");
  }

  @Test
  void theGateSpringMakesCountsByTheRequestsAddress() {
    final FairShare real = new FairShare(makers, new Limits(1, 3, 3, 2, 1, 7, 100));
    final MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("X-Forwarded-For", "203.0.113.7");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    assertThat(real.start(List.of(), 0, 10)).isNull();
    assertThat(real.start(List.of(), 0, 10)).isEqualTo(FairShare.TOO_MANY);
    final MockHttpServletRequest other = new MockHttpServletRequest();
    other.addHeader("X-Forwarded-For", "198.51.100.9");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(other));
    assertThat(real.start(List.of(), 0, 10)).isNull();
  }
}
