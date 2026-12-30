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

  private static SongRequest named(
      final String to, final String from, final String toSounds, final String fromSounds) {
    return new SongRequest(
        to, from, toSounds, fromSounds, "", "", "", "", "", "", "", "", "", "", "", "", "");
  }

  @Test
  void aNameIsRespelledOnlyWhenBothItAndItsSoundAreGiven() {
    assertThat(SongSound.sung("Ann and Bob", named("Ann", "Bob", "", "BAHB")))
        .isEqualTo("Ann and BAHB");
    assertThat(SongSound.sung("Oh, Bob!", named("", "Bob", "AHN", ""))).isEqualTo("Oh, Bob!");
  }

  @Test
  void secondsCountEveryLineAndSectionAndNoBlankLine() {
    // 3 sections, 4 lines, 2 blank lines: 16 + 4 x 5 + 12.
    final String lyrics =
        "[Verse 1]\n"
            + "la la la la la la la la la la\n".repeat(2)
            + "\n[Chorus]\n"
            + "la la la la la la la la la la\n"
            + "  \n[Verse 2]\n"
            + "la la la la la la la la la la\n";
    assertThat(SongSound.seconds(lyrics, 0)).isEqualTo(48);
  }

  @Test
  void aLongLineTakesHalfASecondAWord() {
    // 13 words: 7 seconds, over the 5 of a line.
    final String verse = "[Verse 1]\n" + ("  la  la la la la la la la la la la la la \n").repeat(4);
    assertThat(SongSound.seconds(verse, 0)).isEqualTo(16 + 4 * 7 + 4);
  }

  @Test
  void aLineTakesTwoBarsAtTheTempoAndNeverOverFiveSeconds() {
    final String verse = "[Verse 1]\n" + "la la la la la la la la\n".repeat(8);
    assertThat(SongSound.seconds(verse, 0)).isEqualTo(16 + 8 * 5 + 4);
    assertThat(SongSound.seconds(verse, 72)).isEqualTo(16 + 8 * 5 + 4);
    assertThat(SongSound.seconds(verse, 100)).isEqualTo(16 + 8 * 5 + 4);
    assertThat(SongSound.seconds(verse, 126)).isEqualTo(16 + 8 * 4 + 4);
    assertThat(SongSound.seconds(verse, 107)).isEqualTo(16 + 8 * 4 + 4);
  }

  @Test
  void secondsStayWithinTheShortestAndLongestSong() {
    // 2 sections, 2 lines: 16 + 10 + 8 = 34; one line alone is raised to the minimum.
    assertThat(
            SongSound.seconds("[Verse 1]\nOne two three\n\n[Chorus]\n  four five   six seven ", 0))
        .isEqualTo(34);
    assertThat(SongSound.seconds("[Verse 1]\nOne two three", 0)).isEqualTo(SongSound.MIN_SECONDS);
    final String verse = "[Verse 1]\n" + "la la la la la la la la\n".repeat(8);
    assertThat(SongSound.seconds(verse.repeat(10), 0)).isEqualTo(SongSound.MAX_SECONDS);
  }

  @Test
  void anInstrumentalsTagsAreItsStyleWithoutASingerItsFeelingAndTempo() {
    assertThat(
            SongSound.style(
                SongRequest.instrumental("T", "Calm and Peaceful", "", "swing", "slow", "")))
        .isEqualTo(
            "swing jazz, big band, brass section, walking bass, calm and peaceful, slow tempo,"
                + " gentle, instrumental, no vocals");
    // A style typed in is used as it is, and an empty tempo is left out.
    assertThat(SongSound.style(SongRequest.instrumental("T", "Joyful", "", "sea shanty", "", "")))
        .isEqualTo("sea shanty, joyful, instrumental, no vocals");
    // No style at all leaves the feeling.
    assertThat(SongSound.style(SongRequest.instrumental("T", "Joyful", "", "", "", "")))
        .isEqualTo("joyful, instrumental, no vocals");
  }

  @Test
  void aBroughtSongSoundsAsItsMakerSaysItFeelsNotAsATone() {
    assertThat(
            SongSound.style(
                SongRequest.own("T", "la", "Bittersweet Hope", "", "sea shanty", "", "")))
        .startsWith("sea shanty, ")
        .contains(Catalog.voice("").tags() + ", bittersweet hope")
        .doesNotContain(Catalog.tone("").tags())
        .endsWith("clear vocals");
    // A written song goes by its tone, whatever feeling was sent with it.
    assertThat(SongSound.style(Songs.dana())).contains(Catalog.tone(Songs.dana().tone()).tags());
  }
}
