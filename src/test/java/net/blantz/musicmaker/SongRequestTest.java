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

  @Test
  void anInstrumentalKeepsItsOwnAnswersAndNoneAboutPeople() {
    final SongRequest tune =
        new SongRequest(
            "Dana",
            "Brian",
            "DAY-nuh",
            "BRY-un",
            "Birthday",
            "sister",
            "pop",
            "male",
            "funny",
            "slow",
            "full",
            "in Ohio",
            "her laugh",
            "kayaking",
            " a lake ",
            "plenty",
            "her ex",
            " Instrumental ",
            "  Morning   on the Lake ",
            " Calm ",
            "");
    assertThat(tune)
        .isEqualTo(
            SongRequest.instrumental(
                "Morning on the Lake", "Calm", "a lake", "pop", "slow", "full"));
    assertThat(tune.instrumental()).isTrue();
    assertThat(tune.kind()).isEqualTo(SongRequest.INSTRUMENTAL);
    assertThat(tune.title()).isEqualTo("Morning on the Lake");
    assertThat(tune.feeling()).isEqualTo("Calm");
    assertThat(tune.cover()).isEqualTo("a lake");
    assertThat(tune.style()).isEqualTo("pop");
    assertThat(tune.tempo()).isEqualTo("slow");
    assertThat(tune.length()).isEqualTo("full");
    assertThat(
            java.util.List.of(
                tune.to(),
                tune.from(),
                tune.toSoundsLike(),
                tune.fromSoundsLike(),
                tune.occasion(),
                tune.relationship(),
                tune.voice(),
                tune.tone(),
                tune.howMet(),
                tune.thinkOf(),
                tune.facts(),
                tune.teasing(),
                tune.avoid()))
        .containsOnly("");
  }

  @Test
  void aSongThatIsSungKeepsNoTitleOrFeelingWhateverItsKindSays() {
    final SongRequest sung =
        new SongRequest(
            "Dana", "Brian", "", "", "", "", "pop", "", "", "", "", "", "", "", "", "", "",
            "ballad", "Morning", "Calm", "words");
    assertThat(sung.instrumental()).isFalse();
    assertThat(sung.kind()).isEmpty();
    assertThat(sung.title()).isEmpty();
    assertThat(sung.feeling()).isEmpty();
    assertThat(sung.to()).isEqualTo("Dana");
    assertThat(sung).isEqualTo(Songs.bare("Dana", "Brian").sounding("pop", null, null));
    assertThat(Songs.dana().kind()).isEmpty();
  }

  @Test
  void anInstrumentalNeedsATitleAndAFeelingAndNoNames() {
    assertThat(SongRequest.instrumental(" ", "Calm", "", "", "", "").problem())
        .isEqualTo("Please give the piece a title.");
    assertThat(SongRequest.instrumental("Morning", "", "", "", "", "").problem())
        .isEqualTo("Please say what feeling the music should convey.");
    assertThat(SongRequest.instrumental("Morning", "Calm", "", "", "", "").problem()).isNull();
  }

  @Test
  void anInstrumentalsTitleAndFeelingAreCut() {
    final SongRequest tune =
        SongRequest.instrumental("t".repeat(200), "f".repeat(200), "", "", "", "");
    assertThat(tune.title()).hasSize(ShowController.TITLE_MAX);
    assertThat(tune.feeling()).hasSize(SongRequest.SHORT_MAX);
  }

  @Test
  void anotherSoundOfAnInstrumentalIsStillThatInstrumental() {
    final SongRequest tune =
        SongRequest.instrumental("Morning", "Calm", "a lake", "pop", "slow", "full");
    assertThat(tune.sounding("swing", "male", "upbeat"))
        .isEqualTo(
            SongRequest.instrumental("Morning", "Calm", "a lake", "swing", "upbeat", "full"));
  }

  @Test
  void aBroughtSongKeepsItsLyricsAndHowItSoundsAndNoneAboutPeople() {
    final SongRequest own =
        new SongRequest(
            "Dana",
            "Brian",
            "DAY-nuh",
            "BRY-un",
            "Birthday",
            "sister",
            "pop",
            " Male ",
            "funny",
            "slow",
            "full",
            "in Ohio",
            "her laugh",
            "kayaking",
            " a lake ",
            "plenty",
            "her ex",
            " Lyrics ",
            "  The Long   Way Home ",
            " Wistful ",
            "verse 1\nThe road is long\n\nchorus\nCarry me home");
    final String words = "[Verse 1]\nThe road is long\n\n[Chorus]\nCarry me home";
    assertThat(own)
        .isEqualTo(
            SongRequest.own(
                "The Long Way Home", words, "Wistful", "a lake", "pop", "male", "slow"));
    assertThat(own.own()).isTrue();
    assertThat(own.instrumental()).isFalse();
    assertThat(own.kind()).isEqualTo(SongRequest.OWN);
    assertThat(own.words()).isEqualTo(words);
    assertThat(own.voice()).isEqualTo("male");
    assertThat(own.length()).isEmpty();
    assertThat(own.to()).isEmpty();
    assertThat(own.tone()).isEmpty();
    // Another sound keeps the lyrics; a take's title and lyrics replace them.
    assertThat(own.sounding("swing", "female", "upbeat"))
        .isEqualTo(
            SongRequest.own(
                "The Long Way Home", words, "Wistful", "a lake", "swing", "female", "upbeat"));
    assertThat(own.worded("Home", "[Verse 1]\nNew words"))
        .isEqualTo(
            SongRequest.own(
                "Home", "[Verse 1]\nNew words", "Wistful", "a lake", "pop", "male", "slow"));
  }

  @Test
  void onlyABroughtSongKeepsWordsAndOnlyItsTakeChangesThem() {
    final SongRequest tune =
        new SongRequest(
            "",
            "",
            "",
            "",
            "",
            "",
            "pop",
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
            "instrumental",
            "Morning",
            "Calm",
            "words nobody sings");
    assertThat(tune.words()).isEmpty();
    assertThat(tune.own()).isFalse();
    assertThat(tune.worded("Evening", "la")).isSameAs(tune);
    assertThat(Songs.dana().words()).isEmpty();
    assertThat(Songs.dana().worded("T", "la")).isEqualTo(Songs.dana());
    // Answers kept before the question existed have no words at all.
    assertThat(
            new SongRequest(
                    "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "lyrics",
                    "T", "", null)
                .words())
        .isEmpty();
  }

  @Test
  void aBroughtSongNeedsATitleAndLyricsThatFitOneSong() {
    assertThat(SongRequest.own(" ", "la la", "", "", "", "", "").problem())
        .isEqualTo("Please give the song a title.");
    assertThat(SongRequest.own("Home", " \n ", "", "", "", "", "").problem())
        .isEqualTo("Please write or paste the lyrics.");
    assertThat(SongRequest.own("Home", "la la", "", "", "", "", "").problem()).isNull();
    // 50 lines of 100 letters are just short enough with their heading; one more line is too many.
    final String line = "a".repeat(99) + "\n";
    final SongRequest longest =
        SongRequest.own("Home", line.repeat(49) + "a".repeat(90), "", "", "", "", "");
    assertThat(longest.words()).hasSize(SongRequest.WORDS_MAX);
    assertThat(longest.problem()).isNull();
    assertThat(
            SongRequest.own("Home", line.repeat(49) + "a".repeat(91), "", "", "", "", "").problem())
        .isEqualTo("Those lyrics are too long for one song. Please shorten them.");
  }
}
