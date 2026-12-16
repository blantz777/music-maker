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
