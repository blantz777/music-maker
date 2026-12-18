package com.lantz.musicmaker;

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
    assertThat(props.lyricsUrl()).isEqualTo("http://defiant.blantz.net:8080/v1/messages");
    assertThat(props.lyricsModel()).isEqualTo("brainiac");
    assertThat(props.musicUrl()).isEqualTo("http://defiant.blantz.net:8080/v1/audio/music");
  }
}
