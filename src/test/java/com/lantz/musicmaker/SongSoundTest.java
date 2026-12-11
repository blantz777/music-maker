package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SongSoundTest {

  @Test
  void styleJoinsStyleVoiceToneAndTempo() {
    assertThat(SongSound.style(Songs.dana()))
        .isEqualTo(
            "country, acoustic guitar, pedal steel, fiddle, storytelling, male vocal, playful, fun,"
                + " upbeat, energetic, clear vocals");
  }

  @Test
  void aTypedStyleIsUsedAsItIsAndEmptyTagsAreLeftOut() {
    final SongRequest r =
        new SongRequest(
            "Dana", "Brian", "", "", "", "", "sea shanty", "", "", "", "", "", "", "", "", "", "");
    assertThat(SongSound.style(r))
        .isEqualTo("sea shanty, female vocal, warm, heartfelt, clear vocals");
    assertThat(SongSound.style(Songs.bare("Dana", "Brian")))
        .isEqualTo("female vocal, warm, heartfelt, clear vocals");
  }

  @Test
  void namesAreRespelledAsWholeWordsOnly() {
    final SongRequest r =
        new SongRequest(
            "Ann",
            "Siobhan",
            "AHN",
            "shiv-$AWN",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "");
    assertThat(SongSound.sung("Oh ann, Annie and Ann's hat\nfrom SIOBHAN", r))
        .isEqualTo("Oh AHN, Annie and AHN's hat\nfrom shiv-$AWN");
  }

  @Test
  void lyricsStandWhenNoNameNeedsRespelling() {
    assertThat(SongSound.sung("Oh Dana", Songs.dana())).isEqualTo("Oh Dana");
    final SongRequest noName =
        new SongRequest("", "", "x", "y", "", "", "", "", "", "", "", "", "", "", "", "", "");
    assertThat(SongSound.sung("Oh Dana", noName)).isEqualTo("Oh Dana");
  }

  @Test
  void secondsFollowTheWordsAndSections() {
    // 2 sections, 7 words: 10 + 4 + 8 = 22, raised to the minimum.
    assertThat(SongSound.seconds("[Verse 1]\nOne two three\n\n[Chorus]\n  four five   six seven "))
        .isEqualTo(SongSound.MIN_SECONDS);
    final String verse = "[Verse 1]\n" + "la la la la la la la la\n".repeat(8);
    assertThat(SongSound.seconds(verse)).isEqualTo(10 + 32 + 4);
    assertThat(SongSound.seconds(verse.repeat(10))).isEqualTo(SongSound.MAX_SECONDS);
  }
}
