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

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static net.blantz.appcommons.testing.TestNet.LOOPBACK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.util.ArrayList;
import java.util.List;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudChatResponse;
import org.junit.jupiter.api.Test;

class LyricsWriterTest {

  private static final MusicMakerProperties PROPS =
      Songs.props("http://unused", "http://unused", "x");

  /** Answers every request with {@code text} and keeps the requests. */
  private static final class FakeProvider implements CloudChatProvider {
    private final String text;
    private final List<CloudChatRequest> seen = new ArrayList<>();

    FakeProvider(final String text) {
      this.text = text;
    }

    @Override
    public String name() {
      return "fake";
    }

    @Override
    public CloudChatResponse send(final CloudChatRequest request) {
      seen.add(request);
      return new CloudChatResponse(text, "end_turn");
    }
  }

  @Test
  void promptCarriesEveryAnswerAndTheSections() {
    assertThat(LyricsWriter.prompt(Songs.dana()))
        .isEqualTo(
            """
            Song for: Dana
            From: Brian
            Relationship: Dana is Brian's sister
            Occasion: Birthday
            Tone: funny and light, with affectionate jokes
            Teasing: plenty of teasing about their quirks and habits, always clearly affectionate
            Music style: Country
            How they met: shared a bunk bed in Ohio
            What Brian thinks of when thinking of Dana: her laugh
            Other facts: loves kayaking
            Leave out entirely: her ex Kevin

            Sections, in this order: [Verse 1] [Chorus] [Verse 2] [Chorus] [Outro]

            Start your answer with the line "Title: " and a short title for the song, then the lyrics.""");
  }

  @Test
  void promptLeavesOutWhatWasNotAnsweredAndKeepsATypedStyle() {
    final SongRequest r =
        new SongRequest(
            "Dana", "Brian", "", "", "", "", "sea shanty", "", "", "", "", "", "", "", "", "", "");
    assertThat(LyricsWriter.prompt(r))
        .isEqualTo(
            """
            Song for: Dana
            From: Brian
            Tone: sincere and heartfelt
            Music style: sea shanty

            Sections, in this order: [Verse 1] [Chorus] [Outro]

            Start your answer with the line "Title: " and a short title for the song, then the lyrics.""");
  }

  @Test
  void writeSendsTheSystemRulesAndReadsTitleAndLyrics() {
    final FakeProvider provider =
        new FakeProvider("Title: Dana's Day\n\n[Verse 1]\nHello Dana\n\n[Chorus]\nSing it loud");
    final Lyrics lyrics = new LyricsWriter(PROPS, provider).write(Songs.dana());

    assertThat(lyrics)
        .isEqualTo(new Lyrics("Dana's Day", "[Verse 1]\nHello Dana\n\n[Chorus]\nSing it loud"));
    final CloudChatRequest sent = provider.seen.get(0);
    assertThat(sent.model()).isEqualTo("brainiac");
    assertThat(sent.system()).isEqualTo(LyricsWriter.SYSTEM);
    assertThat(sent.maxTokens()).isEqualTo(100);
    // The rules are the system message alone; the question is the song's answers.
    assertThat(sent.userPrompt()).isEqualTo(LyricsWriter.prompt(Songs.dana()));
    assertThat(sent.extraFields()).isEmpty();
  }

  @Test
  void anAnswerWithNoSectionsIsAskedForAgainThenIsAnError() {
    final FakeProvider provider = new FakeProvider("I can't do that.");
    final LyricsWriter writer = new LyricsWriter(PROPS, provider);
    assertThatThrownBy(() -> writer.write(Songs.dana())).hasMessageContaining("wrote none");
    assertThat(provider.seen).hasSize(LyricsWriter.ATTEMPTS);
  }

  @Test
  void parseDropsMarkdownQuotesChatterAndBlankLines() {
    final String answer =
        "Here you go!\n**Title:** \"Bunk\u2011Bed Blues\"  \n\n\n## [Verse 1]  \nLine \u201Cone\u201D  \n\n\n"
            + "It\u2019s two \u2014 really\n(chorus)\nHook\nBridge:\nOver\nOutro\nBye\n";
    assertThat(LyricsWriter.parse(answer, Songs.dana()))
        .isEqualTo(
            new Lyrics(
                "Bunk-Bed Blues",
                "[Verse 1]\nLine one\nIt's two, really\n\n[Chorus]\nHook\n\n[Bridge]\nOver\n\n[Outro]\nBye"));
  }

  @Test
  void aLineThatOnlyStartsLikeAHeadingIsSung() {
    assertThat(
            LyricsWriter.parse("[Verse 2]\nChorus of angels\nVerse 12 of many", Songs.dana())
                .text())
        .isEqualTo("[Verse 2]\nChorus of angels\nVerse 12 of many");
  }

  @Test
  void linesPastASectionsLimitAreDropped() {
    assertThat(
            LyricsWriter.parse("[Chorus]\na\nb\nc\nd\ne\nf\n[Outro]\ng\nh\ni", Songs.dana()).text())
        .isEqualTo("[Chorus]\na\nb\nc\nd\n\n[Outro]\ng\nh");
  }

  @Test
  void aTitleTheModelRunsOnWithIsCutToTheLongestAMakerMayType() {
    final Lyrics lyrics =
        LyricsWriter.parse("Title:  " + "Day ".repeat(60) + "\n\n[Verse 1]\nHi", Songs.dana());
    assertThat(lyrics.title())
        .hasSize(ShowController.TITLE_MAX - 1)
        .startsWith("Day Day")
        .endsWith("Day");
    assertThat(lyrics.text()).isEqualTo("[Verse 1]\nHi");
  }

  @Test
  void aMissingTitleIsNamedAfterTheRecipient() {
    assertThat(LyricsWriter.parse("[Verse 1]\nHi", Songs.dana()))
        .isEqualTo(new Lyrics("A Song for Dana", "[Verse 1]\nHi"));
  }

  @Test
  void theRealProviderAsksTheModelThroughTheGatewayNotAChatRoute() {
    final WireMockServer wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    try {
      wireMock.stubFor(
          post("/ollama/n/api/chat")
              .willReturn(okJson("{\"message\":{\"content\":\"Title: T\\n\\n[Verse 1]\\nHi\"}}")));
      final MusicMakerProperties props =
          Songs.props(
              "http://" + LOOPBACK + ":" + wireMock.port() + "/ollama/n", "http://unused", "x");
      // Answers that read like a request to paint: on a chat route the router would paint.
      final SongRequest song =
          new SongRequest(
              "Dana",
              "Brian",
              "",
              "",
              "",
              "",
              "",
              "",
              "",
              "",
              "make her laugh, draw a picture of the lake",
              "",
              "",
              "",
              "",
              "",
              "");
      assertThat(new LyricsWriter(props, new ObjectMapper()).write(song))
          .isEqualTo(new Lyrics("T", "[Verse 1]\nHi"));
      wireMock.verify(
          postRequestedFor(urlEqualTo("/ollama/n/api/chat"))
              .withRequestBody(matchingJsonPath("$.model", equalTo("brainiac")))
              .withRequestBody(matchingJsonPath("$.stream", equalTo("false")))
              .withRequestBody(matchingJsonPath("$.think", equalTo("low")))
              .withRequestBody(matchingJsonPath("$.options.num_ctx", equalTo("8192")))
              .withRequestBody(matchingJsonPath("$.options.num_predict", equalTo("100")))
              .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
              .withRequestBody(
                  matchingJsonPath("$.messages[0].content", equalTo(LyricsWriter.SYSTEM)))
              .withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("user")))
              .withRequestBody(
                  matchingJsonPath("$.messages[1].content", equalTo(LyricsWriter.prompt(song)))));
    } finally {
      wireMock.stop();
    }
  }

  @Test
  void typedLyricsKeepTheirLinesAndGetPlainHeadings() {
    final String typed =
        LyricsWriter.typed(
            "verse 1\n  Oh Dana, it\u2019s your day  \n\n\nAnd \"we\" all say\n(chorus)\n"
                + "Sing \u2014 loud\n\n**Outro:**\nBye\tnow");
    assertThat(typed)
        .isEqualTo(
            "[Verse 1]\nOh Dana, it's your day\nAnd we all say\n\n[Chorus]\nSing, loud\n\n"
                + "[Outro]\nBye now");
  }

  @Test
  void typedLyricsWithoutAHeadingStartAVerseAndASectionMayBeAnyLength() {
    assertThat(LyricsWriter.typed("One\nTwo\nThree\nFour\nFive\nSix"))
        .isEqualTo("[Verse 1]\nOne\nTwo\nThree\nFour\nFive\nSix");
    // A heading first is left as the first section.
    assertThat(LyricsWriter.typed("[Chorus]\nOne")).isEqualTo("[Chorus]\nOne");
  }

  @Test
  void typedLyricsWithNothingToSingAreEmpty() {
    assertThat(LyricsWriter.typed("")).isEmpty();
    assertThat(LyricsWriter.typed(" \n\n ")).isEmpty();
    assertThat(LyricsWriter.typed("[Verse 1]\n\n[Chorus]")).isEmpty();
  }

  @Test
  void typedLyricsAreCappedInLinesAndInLength() {
    final String line = "la ".repeat(50).strip();
    final String long81 = (line + "\n").repeat(LyricsWriter.TYPED_LINES + 1) + "[Outro]\nlast";
    final List<String> kept = LyricsWriter.typed(long81).lines().toList();
    // The heading the maker left out, the lines up to the limit, then the outro's heading alone.
    assertThat(kept).hasSize(1 + LyricsWriter.TYPED_LINES + 2);
    assertThat(kept.get(1)).hasSize(LyricsWriter.TYPED_LINE_MAX - 1).endsWith("la");
    assertThat(kept.get(LyricsWriter.TYPED_LINES)).isEqualTo(kept.get(1));
    assertThat(kept.subList(LyricsWriter.TYPED_LINES + 1, kept.size()))
        .containsExactly("", "[Outro]");
    // A line of exactly the limit is kept whole.
    final String exact = "x".repeat(LyricsWriter.TYPED_LINE_MAX);
    assertThat(LyricsWriter.typed(exact + "y")).isEqualTo("[Verse 1]\n" + exact);
    assertThat(LyricsWriter.typed(exact)).isEqualTo("[Verse 1]\n" + exact);
  }
}
