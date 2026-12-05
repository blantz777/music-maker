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
        "loves kayaking");
  }

  /** Only the two names. */
  static SongRequest bare(final String to, final String from) {
    return new SongRequest(
        to, from, null, null, null, null, null, null, null, null, null, null, null, null);
  }

  static MusicMakerProperties props(
      final String lyricsUrl, final String musicUrl, final String dir) {
    return new MusicMakerProperties(lyricsUrl, "key", "brainiac", 100, 5, musicUrl, 2, dir, 10);
  }
}
