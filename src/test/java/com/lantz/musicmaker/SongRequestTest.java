package com.lantz.musicmaker;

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
}
