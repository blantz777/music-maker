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
