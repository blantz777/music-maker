package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class LyricsPictureControllerTest {

  private static final String LYRICS = "[Verse 1]\nHi Dana\nHappy birthday to you";

  private final SongStore store = mock(SongStore.class);
  private final LyricsPictureController controller = new LyricsPictureController(store);

  private void keep(final String id, final String title) {
    when(store.find(id))
        .thenReturn(
            Optional.of(
                new Song(
                    id,
                    title,
                    LYRICS,
                    "pop",
                    Songs.dana(),
                    Instant.parse("2026-12-04T10:00:00Z"))));
  }

  @Test
  void aSongsLyricsComeAsAPictureNamedAfterIt() throws IOException {
    keep("s1", "Dana's Day!");
    final ResponseEntity<byte[]> heart = controller.picture("s1", "heart");
    assertThat(heart.getStatusCode().value()).isEqualTo(200);
    assertThat(heart.getHeaders().getContentType()).hasToString("image/png");
    assertThat(heart.getHeaders().getCacheControl()).isEqualTo("max-age=300");
    assertThat(heart.getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("inline; filename=\"Dana's Day heart.png\"");
    assertThat(heart.getBody())
        .isEqualTo(LyricsPicture.png(LyricsPicture.Kind.HEART, LYRICS, "Dana's Day!"));
    final ResponseEntity<byte[]> spiral = controller.picture("s1", "spiral");
    assertThat(spiral.getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("inline; filename=\"Dana's Day spiral.png\"");
    assertThat(spiral.getBody())
        .isEqualTo(LyricsPicture.png(LyricsPicture.Kind.SPIRAL, LYRICS, "Dana's Day!"));
  }

  @Test
  void noSuchSongOrShapeIsNotFound() throws IOException {
    keep("s1", "T");
    when(store.find("s2")).thenReturn(Optional.empty());
    assertThat(controller.picture("s2", "heart").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.picture("s1", "star").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.picture("s1", "HEART").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void aShapeGoesByItsNameInSmallLetters() {
    assertThat(LyricsPictureController.shape("heart")).contains(LyricsPicture.Kind.HEART);
    assertThat(LyricsPictureController.shape("spiral")).contains(LyricsPicture.Kind.SPIRAL);
    assertThat(LyricsPictureController.shape("")).isEmpty();
  }

  @Test
  void aFileNameIsTheTitleWithoutWhatAFileNameCantHold() {
    assertThat(LyricsPictureController.fileName(" A/B: \"C\" é-1 ", "heart"))
        .isEqualTo("AB C é-1 heart.png");
    assertThat(LyricsPictureController.fileName("?!", "spiral")).isEqualTo("song spiral.png");
  }
}
