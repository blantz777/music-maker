package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SongStoreTest {

  private static final String ID1 = "11111111-1111-1111-1111-111111111111";
  private static final String ID2 = "22222222-2222-2222-2222-222222222222";

  @TempDir Path tmp;

  private static Song song(final String id, final String title, final String when) {
    return new Song(id, title, "[Verse 1]\nHi", "country", Songs.dana(), Instant.parse(when));
  }

  @Test
  void aSavedSongIsFoundWithItsAudio() throws IOException {
    final SongStore store = new SongStore(Songs.props("u", "u", tmp.resolve("songs").toString()));
    final Song song = song(ID1, "Dana's Day", "2026-12-04T10:00:00Z");
    store.save(song, new byte[] {1, 2, 3});

    assertThat(store.find(ID1)).contains(song);
    assertThat(store.audio(ID1))
        .get()
        .satisfies(p -> assertThat(Files.readAllBytes(p)).containsExactly(1, 2, 3));
  }

  @Test
  void unknownAndForeignIdsAreNotFound() {
    final SongStore store = new SongStore(tmp);
    assertThat(store.find(ID1)).isEmpty();
    assertThat(store.audio(ID1)).isEmpty();
    assertThat(store.find("../../etc/passwd")).isEmpty();
    assertThat(store.audio("../../etc/passwd")).isEmpty();
  }

  @Test
  void listIsNewestFirstAndSkipsWhatItCannotRead() throws IOException {
    final SongStore store = new SongStore(tmp);
    store.save(song(ID1, "Older", "2026-12-01T10:00:00Z"), new byte[0]);
    store.save(song(ID2, "Newer", "2026-12-03T10:00:00Z"), new byte[0]);
    Files.writeString(tmp.resolve("33333333-3333-3333-3333-333333333333.json"), "not json");
    Files.createDirectory(tmp.resolve("folder.json"));

    assertThat(store.list()).extracting(Song::title).containsExactly("Newer", "Older");
    assertThat(store.find("33333333-3333-3333-3333-333333333333")).isEmpty();
  }

  @Test
  void listIsEmptyBeforeAnySongAndWhenTheFolderIsAFile() throws IOException {
    assertThat(new SongStore(tmp.resolve("none")).list()).isEmpty();
    final Path file = Files.writeString(tmp.resolve("file"), "x");
    assertThat(new SongStore(file).list()).isEmpty();
  }
}
