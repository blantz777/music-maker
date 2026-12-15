package com.lantz.musicmaker;

import com.lantz.appcommons.GuardedFetcher;
import com.lantz.appcommons.Makers;
import java.nio.file.Path;
import java.time.Duration;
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
   * Downloads a recording from a public web link, for a slideshow.
   *
   * @return the fetcher
   */
  @Bean
  public GuardedFetcher fetcher() {
    return new GuardedFetcher(MAX_RECORDING_BYTES, Duration.ofSeconds(60));
  }
}
