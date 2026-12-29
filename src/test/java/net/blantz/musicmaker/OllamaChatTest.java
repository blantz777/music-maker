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
import java.time.Duration;
import java.util.List;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudChatResponse;
import net.blantz.cloudchat.CloudHttp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OllamaChatTest {

  private static final String CHAT = "/ollama/n/api/chat";

  private WireMockServer wireMock;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    wireMock.stubFor(
        post(urlEqualTo(CHAT))
            .willReturn(okJson("{\"message\":{\"content\":\" hi \"},\"done_reason\":\"length\"}")));
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  private OllamaChat chat(final String think) {
    // A trailing slash on the gateway's address is dropped.
    return new OllamaChat(
        "http://" + LOOPBACK + ":" + wireMock.port() + "/ollama/n/",
        8192,
        think,
        Duration.ofSeconds(5),
        new CloudHttp(new ObjectMapper()));
  }

  private static CloudChatRequest request(final String system) {
    return CloudChatRequest.of("m:1b", system, List.of(), "hello");
  }

  @Test
  void returnsTheAnswerStrippedWithHowTheModelStoppedUnderItsName() {
    final OllamaChat chat = chat("");
    assertThat(chat.name()).isEqualTo("Lyrics API");
    final CloudChatResponse response = chat.send(request(null));
    assertThat(response.text()).isEqualTo("hi");
    assertThat(response.stopReason()).isEqualTo("length");
  }

  @Test
  void aReplyThatDoesNotSayHowItStoppedStopped() {
    wireMock.stubFor(
        post(urlEqualTo(CHAT)).willReturn(okJson("{\"message\":{\"content\":\"x\"}}")));
    assertThat(chat("").send(request(null)).stopReason()).isEqualTo("stop");
  }

  @Test
  void blankThinkingSendsNoThinkFieldAndNoLimitOrSystemMessageUnlessGiven() {
    chat(" ").send(request(null));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(notMatching(".*\"think\".*"))
            .withRequestBody(notMatching(".*num_predict.*"))
            .withRequestBody(notMatching(".*\"system\".*"))
            .withRequestBody(matchingJsonPath("$.model", equalTo("m:1b")))
            .withRequestBody(matchingJsonPath("$.stream", equalTo("false")))
            .withRequestBody(matchingJsonPath("$.options.num_ctx", equalTo("8192")))
            .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("user")))
            .withRequestBody(matchingJsonPath("$.messages[0].content", equalTo("hello"))));
  }

  @Test
  void theRulesGoFirstAsTheSystemMessage() {
    chat("").send(request("rules"));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
            .withRequestBody(matchingJsonPath("$.messages[0].content", equalTo("rules")))
            .withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("user")))
            .withRequestBody(matchingJsonPath("$.messages[1].content", equalTo("hello"))));
  }

  @Test
  void trueAndFalseAreSentAsBooleansALevelAsItsWord() {
    chat("true").send(request(null));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT)).withRequestBody(containing("\"think\":true")));
    chat("false").send(request(null));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT)).withRequestBody(containing("\"think\":false")));
    chat(" low ").send(request(null).withMaxTokens(7));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(containing("\"think\":\"low\""))
            .withRequestBody(matchingJsonPath("$.options.num_predict", equalTo("7"))));
  }

  @Test
  void aFailureIsNamedAfterTheLyrics() {
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(aResponse().withStatus(503)));
    assertThatThrownBy(() -> chat("").send(request(null))).hasMessageContaining("Lyrics API");
  }
}
