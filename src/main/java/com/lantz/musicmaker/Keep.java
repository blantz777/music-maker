package com.lantz.musicmaker;

import com.lantz.appcommons.Retention;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code music-maker.keep.*} settings: how long what a visitor from outside the home network
 * made is kept ({@link Shelf}). What the home network made is kept.
 *
 * @param safeHours how long an outside song or slideshow is guaranteed; after that it gives way
 *     when room is needed
 * @param longestDays how long one is kept at most
 * @param giftDays how long a gift page keeps its song and slideshow, from the gift's making
 */
@ConfigurationProperties(prefix = "music-maker.keep")
public record Keep(
    @DefaultValue("24") int safeHours,
    @DefaultValue("7") int longestDays,
    @DefaultValue("30") int giftDays) {

  /**
   * The same as a rule.
   *
   * @return the guaranteed time and the longest
   */
  public Retention retention() {
    return new Retention(Duration.ofHours(safeHours), Duration.ofDays(longestDays));
  }

  /**
   * How long a gift holds what it plays.
   *
   * @return {@code giftDays} as a length of time
   */
  public Duration gift() {
    return Duration.ofDays(giftDays);
  }
}
