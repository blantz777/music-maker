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

class SongRequestTest {

  @Test
  void answersAreTrimmedAndMissingOnesAreEmpty() {
    final SongRequest r =
        new SongRequest(
            "  Dana\n",
            "Brian",
            null,
            null,
            " Birth\tday ",
            null,
            null,
            " MALE ",
            "Funny",
            null,
            null,
            "line one\nline two",
            null,
            null,
            "  a red\tkayak ",
            " ROAST ",
            " her\tex ");
    assertThat(r.cover()).isEqualTo("a red kayak");
    assertThat(r.teasing()).isEqualTo("roast");
    assertThat(r.avoid()).isEqualTo("her ex");
    assertThat(r.to()).isEqualTo("Dana");
    assertThat(r.occasion()).isEqualTo("Birth day");
    assertThat(r.voice()).isEqualTo("male");
    assertThat(r.tone()).isEqualTo("funny");
    assertThat(r.howMet()).isEqualTo("line one line two");
    assertThat(r.facts()).isEmpty();
    assertThat(r.toSoundsLike()).isEmpty();
  }

  @Test
  void longAnswersAreCut() {
    final SongRequest r =
        new SongRequest(
            "x".repeat(SongRequest.NAME_MAX),
            "y".repeat(SongRequest.NAME_MAX + 1),
            null,
            null,
            "o".repeat(SongRequest.SHORT_MAX + 5),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "a".repeat(SongRequest.LONG_MAX - 1) + " b",
            "c".repeat(SongRequest.LONG_MAX + 1),
            "",
            "");
    assertThat(r.cover()).hasSize(SongRequest.LONG_MAX);
    assertThat(r.to()).hasSize(SongRequest.NAME_MAX);
    assertThat(r.from()).hasSize(SongRequest.NAME_MAX);
    assertThat(r.occasion()).hasSize(SongRequest.SHORT_MAX);
    assertThat(r.facts()).hasSize(SongRequest.LONG_MAX - 1);
  }

  @Test
  void bothNamesAreNeeded() {
    assertThat(Songs.bare("", "Brian").problem()).contains("who the song is for");
    assertThat(Songs.bare("Dana", " ").problem()).contains("who the song is from");
    assertThat(Songs.bare("Dana", "Brian").problem()).isNull();
  }

  @Test
  void anotherSoundKeepsEverythingElse() {
    final SongRequest dana = Songs.dana();
    final SongRequest other = dana.sounding("pop", "female", "slow");
    assertThat(other.style()).isEqualTo("pop");
    assertThat(other.voice()).isEqualTo("female");
    assertThat(other.tempo()).isEqualTo("slow");
    // Each of the three alone, so that none is mistaken for another.
    assertThat(dana.sounding("pop", null, null))
        .isEqualTo(
            new SongRequest(
                "Dana",
                "Brian",
                "",
                "",
                "Birthday",
                "sister",
                "pop",
                "male",
                "funny",
                "upbeat",
                "medium",
                "shared a bunk bed in Ohio",
                "her laugh",
                "loves kayaking",
                "a red kayak on a lake",
                "plenty",
                "her ex Kevin"));
    assertThat(dana.sounding(null, "female", null).voice()).isEqualTo("female");
    assertThat(dana.sounding(null, "female", null).style()).isEqualTo("country");
    assertThat(dana.sounding(null, null, "slow").tempo()).isEqualTo("slow");
    assertThat(dana.sounding(null, null, "slow").tone()).isEqualTo("funny");
    assertThat(dana.sounding(null, null, "slow").length()).isEqualTo("medium");
    // A blank keeps the song's own.
    assertThat(dana.sounding(null, null, null)).isEqualTo(dana);
    assertThat(dana.sounding("", " ", "\t")).isEqualTo(dana);
  }
}
