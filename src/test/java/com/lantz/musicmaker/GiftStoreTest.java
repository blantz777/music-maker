package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GiftStoreTest {

  private static final String ID = "0f8fad5b-d9cb-469f-a165-70867728950e";

  @TempDir Path dir;

  @Test
  void aGiftIsKeptInTheSongsFoldersGiftsAndReadBack() throws Exception {
    final GiftStore store = new GiftStore(Songs.props("l", "m", dir.toString()));
    final Gift gift =
        new Gift(
            ID, "song-1", "", "Brian", "Happy\nbirthday", Instant.parse("2026-12-11T10:00:00Z"));
    store.save(gift);
    assertThat(dir.resolve("gifts").resolve(ID + ".json")).isRegularFile();
    assertThat(store.find(ID)).contains(gift);
    assertThat(Files.readString(dir.resolve("gifts").resolve(ID + ".json")))
        .contains("\"created\":\"2026-12-11T10:00:00Z\"");
  }

  @Test
  void anUnknownIdAForeignIdAndAnUnreadableGiftAreEmpty() throws Exception {
    final GiftStore store = new GiftStore(dir);
    assertThat(store.find(ID)).isEmpty();
    assertThat(store.find("../" + ID.substring(3))).isEmpty();
    Files.writeString(dir.resolve(ID + ".json"), "not json");
    assertThat(store.find(ID)).isEmpty();
  }
}
