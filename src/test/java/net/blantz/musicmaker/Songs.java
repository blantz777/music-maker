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

/** Wizard answers for tests. */
final class Songs {

  private Songs() {}

  /** Dana's birthday song from Brian: every answer filled in but the pronunciations. */
  static SongRequest dana() {
    return new SongRequest(
        "Dana",
        "Brian",
        "",
        "",
        "Birthday",
        "sister",
        "country",
        "male",
        "funny",
        "upbeat",
        "medium",
        "shared a bunk bed in Ohio",
        "her laugh",
        "loves kayaking",
        "a red kayak on a lake",
        "plenty",
        "her ex Kevin");
  }

  /** Only the two names. */
  static SongRequest bare(final String to, final String from) {
    return new SongRequest(
        to, from, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null);
  }

  /** Limits nobody reaches in a test that isn't about them. */
  static Limits roomy() {
    return new Limits(1000, 1000, 1000, 1000, 1000, 1000, Long.MAX_VALUE);
  }

  /** A gate that lets everything through. */
  static FairShare open(final net.blantz.appcommons.Makers makers) {
    return new FairShare(makers, roomy(), () -> 0L, () -> "203.0.113.7");
  }

  /** The time the shelves below read. */
  static final java.time.Instant SHELF_NOW = java.time.Instant.parse("2026-12-20T12:00:00Z");

  /** A day guaranteed, a week at most, a gift 30 days. */
  static Keep keep() {
    return new Keep(24, 7, 30);
  }

  private static Shelf shelf(
      final SongStore songs,
      final ShowStore shows,
      final GiftStore gifts,
      final SongJobs songJobs,
      final ShowJobs showJobs,
      final net.blantz.appcommons.Makers makers) {
    return new Shelf(
        songs,
        shows,
        gifts,
        songJobs,
        showJobs,
        makers,
        keep(),
        java.time.Clock.fixed(SHELF_NOW, java.time.ZoneOffset.UTC));
  }

  /** A shelf over the songs of a test, with nothing else kept. */
  static Shelf shelf(
      final SongStore songs, final SongJobs jobs, final net.blantz.appcommons.Makers makers) {
    return shelf(
        songs,
        org.mockito.Mockito.mock(ShowStore.class),
        org.mockito.Mockito.mock(GiftStore.class),
        jobs,
        org.mockito.Mockito.mock(ShowJobs.class),
        makers);
  }

  /** A shelf over the slideshows of a test, with nothing else kept. */
  static Shelf shelf(
      final ShowStore shows, final ShowJobs jobs, final net.blantz.appcommons.Makers makers) {
    return shelf(
        org.mockito.Mockito.mock(SongStore.class),
        shows,
        org.mockito.Mockito.mock(GiftStore.class),
        org.mockito.Mockito.mock(SongJobs.class),
        jobs,
        makers);
  }

  /** A shelf over the gifts, songs and slideshows of a test. */
  static Shelf shelf(
      final GiftStore gifts,
      final SongStore songs,
      final ShowStore shows,
      final net.blantz.appcommons.Makers makers) {
    return shelf(
        songs,
        shows,
        gifts,
        org.mockito.Mockito.mock(SongJobs.class),
        org.mockito.Mockito.mock(ShowJobs.class),
        makers);
  }

  /** Safety that looks at no picture and reads no words: everything passes. */
  static Safety safety(final net.blantz.appcommons.Makers makers) {
    return safety(null, null, makers);
  }

  /** The address the safety below sees every request come from. */
  static final String FROM = "203.0.113.7";

  /**
   * Safety whose pictures are looked at by {@code eyes} and whose words are read by {@code reader}
   * (either may be missing), with its reports and records in a folder of its own; two reports an
   * hour from one address, every request from {@link #FROM}, the time fixed at {@link #SHELF_NOW},
   * and nothing ever counted as gone.
   */
  static Safety safety(
      final net.blantz.appcommons.SafetyCheck eyes,
      final net.blantz.appcommons.SafetyCheck reader,
      final net.blantz.appcommons.Makers makers) {
    final java.nio.file.Path dir =
        java.nio.file.Path.of(
            System.getProperty("java.io.tmpdir"),
            "music-maker-safety-" + java.util.UUID.randomUUID());
    final java.time.Clock clock = java.time.Clock.fixed(SHELF_NOW, java.time.ZoneOffset.UTC);
    return new Safety(
        eyes,
        reader,
        new net.blantz.appcommons.Reports(dir.resolve("reports"), clock),
        new net.blantz.appcommons.MakerRecords(
            dir.resolve("records.jsonl"), java.time.Duration.ofDays(30), clock),
        makers,
        id -> true,
        2,
        clock,
        () -> FROM);
  }

  static MusicMakerProperties props(
      final String lyricsUrl, final String musicUrl, final String dir) {
    return props(lyricsUrl, musicUrl, "http://localhost:1/art", dir);
  }

  static MusicMakerProperties props(
      final String lyricsUrl, final String musicUrl, final String artUrl, final String dir) {
    return props(lyricsUrl, musicUrl, artUrl, dir, "http://localhost:1");
  }

  static MusicMakerProperties props(
      final String lyricsUrl,
      final String musicUrl,
      final String artUrl,
      final String dir,
      final String whisperUrl) {
    // The one address is the lyrics gateway's and the scene planner's: a test asks one of them.
    return new MusicMakerProperties(
        lyricsUrl,
        "brainiac",
        8192,
        "low",
        100,
        5,
        lyricsUrl,
        "key",
        "brainiac",
        100,
        5,
        musicUrl,
        2,
        dir,
        10,
        artUrl,
        2,
        dir + "/shows",
        3,
        6,
        5,
        "/opt/homebrew/bin/ffmpeg",
        "/opt/homebrew/bin/ffprobe",
        whisperUrl,
        2,
        600,
        "");
  }
}
