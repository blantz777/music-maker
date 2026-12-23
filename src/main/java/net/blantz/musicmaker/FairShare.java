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

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.blantz.appcommons.AddressLimiter;
import net.blantz.appcommons.DailyBudget;
import net.blantz.appcommons.DemoMark;
import net.blantz.appcommons.HomeNetwork;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.ProofOfWork;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Decides whether a visitor may make one more thing. Music Maker is open to anyone, and a song is
 * minutes of work on machines everyone shares, so a visitor from outside the home network gets a
 * fair share and no more: they say who they are (a browser key), one address starts only so many
 * songs and slideshows an hour, only so many are in the making at once, and nothing is made once
 * the shelf is full. Nobody's creation is ever dropped to make room for someone else's.
 *
 * <p>A request straight from the home network ({@link Makers#admin()}) is held only to what
 * protects the machines: how many are in the making, and the full shelf.
 */
@Component
public class FairShare {

  /** Said to a request from outside that carries no browser key. */
  static final String NO_KEY =
      "This browser didn't say who it is. Please reload the page and try again.";

  /** Said when one address has sent its share of requests that change anything. */
  static final String TOO_MANY_WRITES = "That's a lot from one place. Please try again in a while.";

  /** Said when as many as may be are in the making. */
  static final String BUSY =
      "Too many are being made right now. Please try again in a few minutes.";

  /** Said when the maker's own are still in the making. */
  static final String YOURS = "Yours are still being made. Please wait for one to finish.";

  /** Said when one address has started its share of songs and slideshows. */
  static final String TOO_MANY =
      "That's a lot of songs and slideshows from one place. Please try again in an hour or so.";

  /** Said when as many as are kept are kept, and none of them is the maker's own to give up. */
  static final String FULL = "Music Maker is full just now. Please try again another day.";

  /** Said to a visitor from outside who asks to make something at the plain address. */
  static final String DEMO_ONLY =
      "From outside, things are made on the demo page only. Please open Music Maker from there.";

  /** Said when visitors from outside have started as many as a day allows. */
  static final String TODAY = "That's all the demo makes today. Please come back tomorrow.";

  /** Said when a request from outside doesn't carry the moment of work the page does first. */
  static final String NO_PROOF = "This page wasn't ready. Please reload it and try again.";

  private static final Duration HOUR = Duration.ofHours(1);

  private final Makers makers;
  private final Limits limits;
  private final Supplier<String> address;
  private final AddressLimiter starts;
  private final AddressLimiter writes;
  private final DemoUse demo;
  private final DailyBudget budget;
  private final ProofOfWork proof;
  private final BooleanSupplier marked;

  /**
   * Creates the gate.
   *
   * @param makers knows who is asking
   * @param limits the fair share
   * @param demo what the demo address allows
   * @param budget how many visitors from outside start in a day
   * @param proof the moment of work a browser does first
   */
  @Autowired
  public FairShare(
      final Makers makers,
      final Limits limits,
      final DemoUse demo,
      final DailyBudget budget,
      final ProofOfWork proof) {
    this(
        makers,
        limits,
        System::currentTimeMillis,
        FairShare::caller,
        demo,
        budget,
        proof,
        DemoMark::current);
  }

  /** A gate with no end to the day and no work asked for, on the demo address: for tests. */
  FairShare(
      final Makers makers,
      final Limits limits,
      final LongSupplier now,
      final Supplier<String> address) {
    this(
        makers,
        limits,
        now,
        address,
        new DemoUse(Integer.MAX_VALUE, 0, "../demo/music/"),
        new DailyBudget(null, Integer.MAX_VALUE, Clock.systemUTC()),
        new ProofOfWork(0, HOUR, Clock.systemUTC()),
        () -> true);
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  FairShare(
      final Makers makers,
      final Limits limits,
      final LongSupplier now,
      final Supplier<String> address,
      final DemoUse demo,
      final DailyBudget budget,
      final ProofOfWork proof,
      final BooleanSupplier marked) {
    this.demo = demo;
    this.budget = budget;
    this.proof = proof;
    this.marked = marked;
    this.makers = makers;
    this.limits = limits;
    this.address = address;
    this.starts = new AddressLimiter(limits.maxPerAddressPerHour(), HOUR, now);
    this.writes = new AddressLimiter(limits.maxWritesPerAddressPerHour(), HOUR, now);
  }

  /**
   * Whether a request that changes or makes anything may go on at all, asked before its body is
   * read. The home network always may.
   *
   * @param visitor who sent it
   * @param from the address it came from
   * @return a sentence for the page if it may not, else {@code null}
   */
  public @Nullable String entry(final Makers.Visitor visitor, final String from) {
    if (visitor.admin()) return null;
    if (visitor.key().isEmpty()) return NO_KEY;
    return writes.allow(from) ? null : TOO_MANY_WRITES;
  }

  /**
   * Whether too many are in the making for one more, for anyone or for this maker. Nothing is
   * counted, so it can be asked before an upload is read and again when the job starts.
   *
   * @param unfinished the ids of the songs, or of the slideshows, in the making
   * @return a sentence for the page if so, else {@code null}
   */
  public @Nullable String busy(final List<String> unfinished) {
    if (unfinished.size() >= limits.maxWaiting()) return BUSY;
    if (!makers.admin()
        && unfinished.stream().filter(makers::own).count() >= limits.maxWaitingPerMaker()) {
      return YOURS;
    }
    return null;
  }

  /**
   * Whether the current visitor may start one more song or slideshow, and counts it against their
   * address if so. A browser key is the browser's own word, so a new key for each one would slip
   * past every limit per maker; the address the proxy saw is not the sender's to choose. Counted
   * last, so that one refused for another reason costs nothing.
   *
   * @param unfinished the ids of the songs, or of the slideshows, in the making
   * @param held how many would be kept or in the making once the maker's own oldest have made room
   * @param most how many are kept
   * @return a sentence for the page if they may not, else {@code null}
   */
  public @Nullable String start(final List<String> unfinished, final int held, final int most) {
    final String busy = busy(unfinished);
    if (busy != null) return busy;
    if (held >= most) return FULL;
    if (makers.admin()) return null;
    // The day's count for all visitors from outside is looked at before the address's share is
    // counted, and taken from only once nothing else refuses.
    final boolean outside = makers.visiting();
    if (outside && budget.left() <= 0) return TODAY;
    if (!starts.allow(address.get())) return TOO_MANY;
    return !outside || budget.take() ? null : TODAY;
  }

  /**
   * Whether a request to make something came the way it must: from the home network, or from
   * outside through the demo address.
   *
   * @param outside whether it came from outside the home network
   * @param demoMarked whether the reverse proxy marked it as the demo address's
   * @return a sentence for the page if it didn't, else {@code null}
   */
  public @Nullable String way(final boolean outside, final boolean demoMarked) {
    return !outside || demoMarked ? null : DEMO_ONLY;
  }

  /**
   * Whether a request to start a song or slideshow carries the work a browser does first, and uses
   * that work up. The home network does none.
   *
   * @param outside whether it came from outside the home network
   * @param answer the request's {@link ProofOfWork#HEADER}
   * @return a sentence for the page if it doesn't, else {@code null}
   */
  public @Nullable String proved(final boolean outside, final @Nullable String answer) {
    return !outside || proof.spend(answer) ? null : NO_PROOF;
  }

  /**
   * A challenge for the page to answer before it starts a song or slideshow.
   *
   * @return the challenge and how many zero bits its answer's hash starts with
   */
  public Map<String, Object> challenge() {
    return Map.of("challenge", proof.challenge(), "bits", proof.bits());
  }

  /**
   * What the page tells a visitor from outside about making things.
   *
   * @return whether this is the demo address, where it is, and how many more are made today
   */
  public Map<String, Object> demo() {
    return Map.of("open", marked.getAsBoolean(), "link", demo.link(), "left", budget.left());
  }

  /**
   * Whether one more MP4 may be asked for.
   *
   * @param filming how many are being made or wait their turn
   * @return a sentence for the page if not, else {@code null}
   */
  public @Nullable String film(final int filming) {
    return filming >= limits.maxVideosWaiting() ? BUSY : null;
  }

  /**
   * How many gift pages are kept.
   *
   * @return {@code music-maker.max-gifts}
   */
  public int gifts() {
    return limits.maxGifts();
  }

  /** The address the current request came from; none outside a request. */
  static String caller() {
    if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web)) {
      return "";
    }
    return HomeNetwork.address(web.getRequest());
  }
}
