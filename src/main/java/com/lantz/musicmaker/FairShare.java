package com.lantz.musicmaker;

import com.lantz.appcommons.AddressLimiter;
import com.lantz.appcommons.HomeNetwork;
import com.lantz.appcommons.Makers;
import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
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

  private static final Duration HOUR = Duration.ofHours(1);

  private final Makers makers;
  private final Limits limits;
  private final Supplier<String> address;
  private final AddressLimiter starts;
  private final AddressLimiter writes;

  /**
   * Creates the gate.
   *
   * @param makers knows who is asking
   * @param limits the fair share
   */
  @Autowired
  public FairShare(final Makers makers, final Limits limits) {
    this(makers, limits, System::currentTimeMillis, FairShare::caller);
  }

  FairShare(
      final Makers makers,
      final Limits limits,
      final LongSupplier now,
      final Supplier<String> address) {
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
    if (!makers.admin() && !starts.allow(address.get())) return TOO_MANY;
    return null;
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
