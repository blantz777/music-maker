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

  @Test
  void pruningDropsTheGiftsThatNoLongerPlayAndTheOldestPastTheLimit() throws Exception {
    final GiftStore store = new GiftStore(dir);
    final java.time.Instant t = java.time.Instant.parse("2026-12-11T10:00:00Z");
    final String[] ids = new String[5];
    for (int i = 0; i < 5; i++) {
      ids[i] = "00000000-0000-0000-0000-00000000000" + i;
      // The song of gift 1 is gone.
      store.save(new Gift(ids[i], i == 1 ? "gone" : "song", "", "From", "", t.plusSeconds(i)));
    }
    Files.writeString(dir.resolve("not-a-gift.json"), "not json");
    store.prune(g -> !g.songId().equals("gone"), 3);
    // Of 0, 2, 3 and 4, the newest three.
    assertThat(store.find(ids[4])).isPresent();
    assertThat(store.find(ids[3])).isPresent();
    assertThat(store.find(ids[2])).isPresent();
    assertThat(store.find(ids[1])).isEmpty();
    assertThat(store.find(ids[0])).isEmpty();
    assertThat(dir.resolve("not-a-gift.json")).doesNotExist();
    // With room for all, nothing more goes.
    store.prune(g -> true, 3);
    try (java.util.stream.Stream<java.nio.file.Path> files = Files.list(dir)) {
      assertThat(files).hasSize(3);
    }
  }

  @Test
  void onlyAnIdNamesAGiftsFile() throws Exception {
    // A gift kept beside the gifts' folder, where a made-up id would point.
    final Gift stray = new Gift(ID, "song", "", "From", "", Instant.parse("2026-12-11T10:00:00Z"));
    new GiftStore(dir).save(stray);
    final GiftStore store = new GiftStore(dir.resolve("gifts"));
    Files.createDirectories(dir.resolve("gifts"));
    assertThat(dir.resolve("gifts").resolve("../" + ID + ".json")).exists();
    assertThat(store.find("../" + ID)).isEmpty();
    store.remove("../" + ID);
    assertThat(dir.resolve(ID + ".json")).exists();
  }

  @Test
  void aGiftThatNoLongerPlaysGoesHoweverNewItIs() throws Exception {
    final GiftStore store = new GiftStore(dir);
    final Instant t = Instant.parse("2026-12-11T10:00:00Z");
    final String older = "00000000-0000-0000-0000-000000000001";
    final String newer = "00000000-0000-0000-0000-000000000002";
    store.save(new Gift(older, "song", "", "From", "", t));
    store.save(new Gift(newer, "gone", "", "From", "", t.plusSeconds(60)));
    store.prune(g -> !g.songId().equals("gone"), 5);
    assertThat(store.find(older)).isPresent();
    assertThat(store.find(newer)).isEmpty();
  }

  @Test
  void pruningBeforeAnyGiftIsKeptDoesNothing() {
    final GiftStore store = new GiftStore(dir.resolve("none-yet"));
    store.prune(g -> true, 3);
    assertThat(dir.resolve("none-yet")).doesNotExist();
  }

  @Test
  void theGiftsAreListedAndOneIsRemoved() throws Exception {
    final GiftStore store = new GiftStore(dir.resolve("gifts"));
    assertThat(store.list()).isEmpty();
    final java.time.Instant t = java.time.Instant.parse("2026-12-11T10:00:00Z");
    final Gift a = new Gift("00000000-0000-0000-0000-000000000001", "s", "", "From", "", t);
    final Gift b = new Gift("00000000-0000-0000-0000-000000000002", "s", "", "From", "", t);
    store.save(a);
    store.save(b);
    Files.writeString(dir.resolve("gifts").resolve("broken.json"), "not json");
    assertThat(store.list()).containsExactlyInAnyOrder(a, b);
    store.remove(a.id());
    store.remove(a.id());
    store.remove("../broken");
    assertThat(store.list()).containsExactly(b);
    assertThat(dir.resolve("gifts").resolve("broken.json")).exists();
  }
}
