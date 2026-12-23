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

import java.time.Duration;
import net.blantz.appcommons.Retention;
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
