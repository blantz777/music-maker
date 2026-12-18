package com.lantz.musicmaker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * Music Maker: a wizard page at {@code /} that asks who a song is for and what it should say, and
 * an API at {@code /api} that turns the answers into a song. The lyrics come from the router's
 * {@code brainiac} route and the music from its {@code /v1/audio/music} endpoint; finished songs
 * are kept on disk.
 */
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
@EnableConfigurationProperties({
  MusicMakerProperties.class,
  Limits.class,
  Keep.class,
  DemoUse.class,
  SafetyUse.class
})
// Not a utility class: Spring instantiates (and CGLIB-proxies) it as a @Configuration, so it needs
// a non-private constructor. Same targeted suppression as the other apps in this workspace.
@SuppressWarnings("PMD.UseUtilityClass")
public class MusicMakerApplication {

  /**
   * Starts the application.
   *
   * @param args command-line arguments
   */
  public static void main(final String[] args) {
    SpringApplication.run(MusicMakerApplication.class, args);
  }
}
