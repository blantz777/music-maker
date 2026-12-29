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

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MusicMakerApplicationTest {

  @TempDir static Path songs;

  @DynamicPropertySource
  static void props(final DynamicPropertyRegistry registry) {
    registry.add("cluster.config", () -> "/nonexistent/cluster.properties");
    registry.add("music-maker.songs-dir", songs::toString);
    registry.add("music-maker.safety.reports-dir", () -> songs.resolve("reports").toString());
    registry.add(
        "music-maker.safety.records-file", () -> songs.resolve("records.jsonl").toString());
  }

  @Autowired private RestTestClient http;
  @Autowired private MusicMakerProperties props;

  @Test
  void servesChoicesSongsAndHealth() {
    assertThat(get("/api/choices")).contains("\"occasions\":[\"Birthday\"", "\"id\":\"country\"");
    assertThat(get("/api/songs")).isEqualTo("[]");
    http.get().uri("/api/songs/nope").exchange().expectStatus().isNotFound();
    http.get().uri("/api/songs/nope/audio").exchange().expectStatus().isNotFound();
    http.post()
        .uri("/api/songs")
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .body("{\"to\":\"Dana\"}")
        .exchange()
        .expectStatus()
        .isBadRequest();
    assertThat(get("/actuator/health")).contains("UP");
  }

  private String get(final String uri) {
    return http.get().uri(uri).exchange().expectBody(String.class).returnResult().getResponseBody();
  }

  @Test
  void theLyricsAndMusicUrlsComeFromTheClusterKeys() {
    // The lyrics model is asked by its own name through the gateway, with the router's settings.
    assertThat(props.lyricsGatewayUrl())
        .isEqualTo("http://defiant.blantz.net:8080/ollama/ultra128");
    assertThat(props.lyricsModel()).isEqualTo("gpt-oss:120b");
    assertThat(props.lyricsNumCtx()).isEqualTo(32768);
    assertThat(props.lyricsThink()).isEqualTo("medium");
    assertThat(props.lyricsMaxTokens()).isEqualTo(8192);
    assertThat(props.scenesUrl()).isEqualTo("http://defiant.blantz.net:8080/v1/messages");
    assertThat(props.scenesModel()).isEqualTo("brainiac");
    assertThat(props.musicUrl()).isEqualTo("http://defiant.blantz.net:8080/v1/audio/music");
  }
}
