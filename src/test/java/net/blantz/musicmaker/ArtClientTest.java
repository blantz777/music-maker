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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static net.blantz.appcommons.testing.TestNet.LOOPBACK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ArtClientTest {

  private WireMockServer wireMock;
  private ArtClient client;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    client =
        new ArtClient(
            Songs.props("u", "m", "http://" + LOOPBACK + ":" + wireMock.port() + "/art", "x"));
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  @Test
  void aSlideIsAskedForWideAndACoverSquare() throws Exception {
    wireMock.stubFor(post("/art").willReturn(aResponse().withBody(new byte[] {7, 8})));
    assertThat(client.paint(ArtClient.Kind.SLIDE, "a lake")).containsExactly(7, 8);
    wireMock.verify(
        postRequestedFor(urlEqualTo("/art"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(matchingJsonPath("$.kind", equalTo("slide")))
            .withRequestBody(matchingJsonPath("$.prompt", equalTo("a lake")))
            .withRequestBody(matchingJsonPath("$.width", equalTo("1280")))
            .withRequestBody(matchingJsonPath("$.height", equalTo("720"))));
    client.paint(ArtClient.Kind.COVER, "a kayak");
    wireMock.verify(
        postRequestedFor(urlEqualTo("/art"))
            .withRequestBody(matchingJsonPath("$.kind", equalTo("cover")))
            .withRequestBody(matchingJsonPath("$.width", equalTo("1024")))
            .withRequestBody(matchingJsonPath("$.height", equalTo("1024"))));
  }

  @Test
  void aRouterThatHasNoPictureIsAnError() {
    wireMock.stubFor(post("/art").willReturn(aResponse().withStatus(503).withBody("{}")));
    assertThatThrownBy(() -> client.paint(ArtClient.Kind.SLIDE, "x"))
        .isInstanceOf(IOException.class)
        .hasMessage("art error: HTTP 503 from the router");
    wireMock.stubFor(post("/art").willReturn(aResponse().withStatus(200)));
    assertThatThrownBy(() -> client.paint(ArtClient.Kind.SLIDE, "x"))
        .isInstanceOf(IOException.class)
        .hasMessage("art error: no picture");
  }

  @Test
  void aPictureThatTakesTooLongTimesOut() {
    wireMock.stubFor(
        post("/art").willReturn(aResponse().withFixedDelay(4000).withBody(new byte[] {1})));
    assertThatThrownBy(() -> client.paint(ArtClient.Kind.SLIDE, "x"))
        .isInstanceOf(HttpTimeoutException.class);
  }
}
