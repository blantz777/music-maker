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

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import net.blantz.appcommons.DailyBudget;
import net.blantz.appcommons.GuardedFetcher;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.ProofOfWork;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What Music Maker takes from the apps' shared library, set up with its own settings. */
@Configuration
public class Shared {

  /** The largest recording taken from a link, as for an upload. */
  static final long MAX_RECORDING_BYTES = 100L * 1024 * 1024;

  /**
   * Who made each song and slideshow, so that only its maker can rename or delete it.
   *
   * @param dir where the makers' files are kept
   * @param most how many songs, and how many slideshows, one maker keeps
   * @return the makers
   */
  @Bean
  public Makers makers(
      @Value("${music-maker.makers-dir:makers}") final String dir,
      @Value("${music-maker.max-per-maker:10}") final int most) {
    return new Makers(Path.of(dir), most);
  }

  /**
   * How many songs and slideshows visitors from outside start in a day, counted in a file beside
   * the makers' folder so that a restart doesn't hand out the day again.
   *
   * @param dir where the makers' files are kept
   * @param demo how many a day
   * @return the day's budget
   */
  @Bean
  public DailyBudget demoBudget(
      @Value("${music-maker.makers-dir:makers}") final String dir, final DemoUse demo) {
    return new DailyBudget(
        Path.of(dir).resolveSibling("demo-day"),
        demo.perDay(),
        Clock.system(java.time.ZoneId.systemDefault()));
  }

  /**
   * The moment of work a browser does before a song or slideshow from outside is started.
   *
   * @param demo how much work
   * @return the check
   */
  @Bean
  public ProofOfWork proofOfWork(final DemoUse demo) {
    return new ProofOfWork(demo.proofBits(), Duration.ofMinutes(10), Clock.systemUTC());
  }

  /**
   * Downloads a recording from a public web link, for a slideshow.
   *
   * @return the fetcher
   */
  @Bean
  public GuardedFetcher fetcher() {
    return new GuardedFetcher(MAX_RECORDING_BYTES, Duration.ofSeconds(60));
  }
}
