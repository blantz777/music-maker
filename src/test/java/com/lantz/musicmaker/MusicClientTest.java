package com.lantz.musicmaker;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.lantz.appcommons.testing.TestNet.LOOPBACK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MusicClientTest {

  private WireMockServer wireMock;
  private MusicClient client;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    client = client(2);
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  private MusicClient client(final long timeoutSeconds) {
    return new MusicClient(
        new MusicMakerProperties(
            "u",
            "k",
            "m",
            1,
            1,
            "http://" + LOOPBACK + ":" + wireMock.port() + "/v1/audio/music",
            timeoutSeconds,
            "x",
            10,
            "a",
            1,
            "s",
            1,
            1,
            1,
            "f",
            "p",
            "w",
            1),
        new ObjectMapper());
  }

  @Test
  void sendsTheSongToTheRouterAndReturnsItsAudio() throws Exception {
    wireMock.stubFor(
        post("/v1/audio/music").willReturn(aResponse().withBody(new byte[] {7, 8, 9})));

    assertThat(client.compose("country, male vocal", "[Verse 1]\nHi", 60, 126))
        .containsExactly(7, 8, 9);

    wireMock.verify(
        postRequestedFor(urlEqualTo("/v1/audio/music"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(matchingJsonPath("$.prompt", equalTo("country, male vocal")))
            .withRequestBody(matchingJsonPath("$.lyrics", equalTo("[Verse 1]\nHi")))
            .withRequestBody(matchingJsonPath("$.duration", equalTo("60")))
            .withRequestBody(matchingJsonPath("$.bpm", equalTo("126")))
            .withRequestBody(matchingJsonPath("$.format", equalTo("mp3"))));
  }

  @Test
  void theTempoIsLeftToTheModelWhenNotSet() throws Exception {
    wireMock.stubFor(post("/v1/audio/music").willReturn(aResponse().withBody(new byte[] {1})));
    client.compose("pop", "la", 60, 0);
    wireMock.verify(
        postRequestedFor(urlEqualTo("/v1/audio/music"))
            .withRequestBody(notMatching(".*\"bpm\".*")));
  }

  @Test
  void aRouterThatHasNoSongIsAnError() {
    wireMock.stubFor(
        post("/v1/audio/music")
            .willReturn(aResponse().withStatus(503).withBody("{\"error\":\"music failed\"}")));
    assertThatThrownBy(() -> client.compose("pop", "la", 60, 0))
        .isInstanceOf(IOException.class)
        .hasMessage("music error: HTTP 503 from the router");

    wireMock.stubFor(post("/v1/audio/music").willReturn(aResponse().withStatus(200)));
    assertThatThrownBy(() -> client.compose("pop", "la", 60, 0))
        .isInstanceOf(IOException.class)
        .hasMessage("music error: no audio");
  }

  @Test
  void aSongThatTakesTooLongTimesOut() {
    wireMock.stubFor(
        post("/v1/audio/music")
            .willReturn(aResponse().withFixedDelay(3000).withBody(new byte[] {1})));
    assertThatThrownBy(() -> client(1).compose("pop", "la", 60, 0))
        .isInstanceOf(HttpTimeoutException.class);
  }
}
