package com.lantz.musicmaker;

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
  static FairShare open(final com.lantz.appcommons.Makers makers) {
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
      final com.lantz.appcommons.Makers makers) {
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
      final SongStore songs, final SongJobs jobs, final com.lantz.appcommons.Makers makers) {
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
      final ShowStore shows, final ShowJobs jobs, final com.lantz.appcommons.Makers makers) {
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
      final com.lantz.appcommons.Makers makers) {
    return shelf(
        songs,
        shows,
        gifts,
        org.mockito.Mockito.mock(SongJobs.class),
        org.mockito.Mockito.mock(ShowJobs.class),
        makers);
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
    return new MusicMakerProperties(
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
        2);
  }
}
