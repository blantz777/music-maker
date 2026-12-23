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
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import net.blantz.appcommons.Makers;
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
    final FairShare real =
        new FairShare(
            makers,
            new Limits(1, 3, 3, 2, 1, 7, 100),
            new DemoUse(50, 0, "../demo/music/"),
            new net.blantz.appcommons.DailyBudget(null, 50, java.time.Clock.systemUTC()),
            new net.blantz.appcommons.ProofOfWork(
                0, java.time.Duration.ofMinutes(10), java.time.Clock.systemUTC()));
    assertThat(real.demo()).containsEntry("open", false);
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

  /** A gate with 2 a day for everyone outside, 4 bits of work, on or off the demo address. */
  private FairShare demo(final net.blantz.appcommons.DailyBudget budget, final boolean marked) {
    return new FairShare(
        makers,
        new Limits(9, 9, 9, 9, 1, 7, 100),
        now::get,
        address::get,
        new DemoUse(2, 4, "../demo/music/"),
        budget,
        new net.blantz.appcommons.ProofOfWork(
            4, java.time.Duration.ofMinutes(10), java.time.Clock.systemUTC()),
        () -> marked);
  }

  @Test
  void allVisitorsFromOutsideTogetherStartOnlySoManyADay() {
    final net.blantz.appcommons.DailyBudget budget =
        new net.blantz.appcommons.DailyBudget(null, 2, java.time.Clock.systemUTC());
    final FairShare demo = demo(budget, true);
    when(makers.visiting()).thenReturn(true);
    assertThat(demo.demo()).isEqualTo(Map.of("open", true, "link", "../demo/music/", "left", 2));
    // One refused for another reason takes nothing from the day.
    assertThat(demo.start(List.of(), 10, 10)).isEqualTo(FairShare.FULL);
    assertThat(demo.start(List.of(), 0, 10)).isNull();
    address.set("198.51.100.9");
    assertThat(demo.start(List.of(), 0, 10)).isNull();
    assertThat(demo.demo()).containsEntry("left", 0);
    // Whatever address asks next, and it costs that address none of its own share.
    address.set("192.0.2.1");
    for (int i = 0; i < 12; i++)
      assertThat(demo.start(List.of(), 0, 10)).isEqualTo(FairShare.TODAY);
    // Nobody at home is counted or stopped: not another machine there, and not the owner's.
    when(makers.visiting()).thenReturn(false);
    assertThat(demo.start(List.of(), 0, 10)).isNull();
    when(makers.admin()).thenReturn(true);
    assertThat(demo.start(List.of(), 0, 10)).isNull();
    assertThat(demo(budget, false).demo()).containsEntry("open", false);
  }

  @Test
  void theDayCanRunOutBetweenTheLookAndTheTaking() {
    // A budget that says one is left and then has none to give: another request took it.
    final net.blantz.appcommons.DailyBudget gone =
        new net.blantz.appcommons.DailyBudget(null, 1, java.time.Clock.systemUTC()) {
          @Override
          public boolean take() {
            return false;
          }
        };
    when(makers.visiting()).thenReturn(true);
    assertThat(demo(gone, true).start(List.of(), 0, 10)).isEqualTo(FairShare.TODAY);
  }

  @Test
  void fromOutsideThingsAreMadeOnlyThroughTheDemoAddress() {
    final FairShare demo =
        demo(new net.blantz.appcommons.DailyBudget(null, 2, java.time.Clock.systemUTC()), true);
    assertThat(demo.way(true, false)).isEqualTo(FairShare.DEMO_ONLY);
    assertThat(demo.way(true, true)).isNull();
    assertThat(demo.way(false, false)).isNull();
  }

  @Test
  void aSongFromOutsideCostsTheBrowserAMomentOfWork() throws Exception {
    final FairShare demo =
        demo(new net.blantz.appcommons.DailyBudget(null, 2, java.time.Clock.systemUTC()), true);
    final Map<String, Object> asked = demo.challenge();
    assertThat(asked).containsOnlyKeys("challenge", "bits").containsEntry("bits", 4);
    final String challenge = (String) asked.get("challenge");
    String answer = null;
    String wrong = null;
    for (int n = 0; answer == null || wrong == null; n++) {
      final byte[] hash =
          java.security.MessageDigest.getInstance("SHA-256")
              .digest((challenge + ":" + n).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      if ((hash[0] & 0xF0) == 0) answer = challenge + ":" + n;
      else wrong = challenge + ":" + n;
    }
    final boolean visitor = true;
    assertThat(demo.proved(visitor, null)).isEqualTo(FairShare.NO_PROOF);
    assertThat(demo.proved(visitor, wrong)).isEqualTo(FairShare.NO_PROOF);
    assertThat(demo.proved(visitor, answer)).isNull();
    // Good once.
    assertThat(demo.proved(visitor, answer)).isEqualTo(FairShare.NO_PROOF);
    // The home network does no work.
    assertThat(demo.proved(false, null)).isNull();
  }
}
