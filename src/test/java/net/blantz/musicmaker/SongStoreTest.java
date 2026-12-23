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
  void keepsAsManySongsAsItIsToldTo() {
    assertThat(new SongStore(tmp, 7).most()).isEqualTo(7);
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
    final SongStore store = new SongStore(tmp, 10);
    assertThat(store.find(ID1)).isEmpty();
    assertThat(store.audio(ID1)).isEmpty();
    assertThat(store.find("../../etc/passwd")).isEmpty();
    assertThat(store.audio("../../etc/passwd")).isEmpty();
  }

  @Test
  void listIsNewestFirstAndSkipsWhatItCannotRead() throws IOException {
    final SongStore store = new SongStore(tmp, 10);
    store.save(song(ID1, "Older", "2026-12-01T10:00:00Z"), new byte[0]);
    store.save(song(ID2, "Newer", "2026-12-03T10:00:00Z"), new byte[0]);
    Files.writeString(tmp.resolve("33333333-3333-3333-3333-333333333333.json"), "not json");
    Files.createDirectory(tmp.resolve("folder.json"));

    assertThat(store.list()).extracting(Song::title).containsExactly("Newer", "Older");
    assertThat(store.find("33333333-3333-3333-3333-333333333333")).isEmpty();
  }

  @Test
  void onlyItsOwnFilesAreSongs() throws IOException {
    // A real song one folder up, and a copy of its JSON under another name in the store's folder.
    new SongStore(tmp, 10).save(song(ID1, "Outside", "2026-12-01T10:00:00Z"), new byte[] {1});
    final Path inner = Files.createDirectory(tmp.resolve("inner"));
    Files.copy(tmp.resolve(ID1 + ".json"), inner.resolve("copy.txt"));
    final SongStore store = new SongStore(inner, 10);

    assertThat(store.find("../" + ID1)).isEmpty();
    assertThat(store.audio("../" + ID1)).isEmpty();
    assertThat(store.list()).isEmpty();
  }

  @Test
  void savingDropsTheOldestSongsPastTheLimit() throws IOException {
    final SongStore store = new SongStore(tmp, 2);
    final String id3 = "33333333-3333-3333-3333-333333333333";
    store.save(song(ID1, "Oldest", "2026-12-01T10:00:00Z"), new byte[] {1});
    store.save(song(ID2, "Middle", "2026-12-02T10:00:00Z"), new byte[] {2});
    assertThat(store.list()).extracting(Song::title).containsExactly("Middle", "Oldest");

    store.save(song(id3, "Newest", "2026-12-03T10:00:00Z"), new byte[] {3});

    assertThat(store.list()).extracting(Song::title).containsExactly("Newest", "Middle");
    assertThat(store.find(ID1)).isEmpty();
    assertThat(store.audio(ID1)).isEmpty();
    assertThat(store.audio(ID2)).isPresent();
    assertThat(tmp).isDirectoryNotContaining("glob:**" + ID1 + "*");
  }

  @Test
  void removingTakesTheSongItsAudioAndItsCover() throws IOException {
    final SongStore store = new SongStore(tmp, 5);
    store.save(song(ID1, "One", "2026-12-01T10:00:00Z"), new byte[] {1});
    store.save(song(ID2, "Two", "2026-12-02T10:00:00Z"), new byte[] {2});
    Files.write(store.file(ID1, "jpg"), new byte[] {9});
    assertThat(store.remove(ID1)).isTrue();
    assertThat(tmp).isDirectoryNotContaining("glob:**" + ID1 + "*");
    assertThat(store.find(ID2)).isPresent();
    assertThat(store.audio(ID2)).isPresent();
    assertThat(store.remove(ID1)).isFalse();
    assertThat(store.remove("../" + ID2)).isFalse();
    assertThat(store.find(ID2)).isPresent();
  }

  @Test
  void renamingChangesOnlyTheTitle() throws IOException {
    final SongStore store = new SongStore(tmp, 5);
    final Song one = song(ID1, "One", "2026-12-01T10:00:00Z");
    store.save(one, new byte[] {1});
    assertThat(store.rename(ID1, "Uno")).isTrue();
    assertThat(store.find(ID1))
        .contains(new Song(ID1, "Uno", one.lyrics(), one.style(), one.request(), one.created()));
    assertThat(store.audio(ID1)).isPresent();
    assertThat(store.rename(ID2, "x")).isFalse();
    assertThat(store.find(ID2)).isEmpty();
  }

  @Test
  void aCoverIsKeptBesideItsSongAndGoesWithIt() throws IOException {
    final SongStore store = new SongStore(tmp, 1);
    store.save(song(ID1, "Older", "2026-12-01T10:00:00Z"), new byte[] {1});
    assertThat(store.cover(ID1)).isEmpty();
    assertThat(store.file(ID1, "jpg")).isEqualTo(tmp.resolve(ID1 + ".jpg"));
    assertThat(store.file(ID1, "cover.png")).isEqualTo(tmp.resolve(ID1 + ".cover.png"));
    Files.write(store.file(ID1, "jpg"), new byte[] {9});
    assertThat(store.cover(ID1)).contains(tmp.resolve(ID1 + ".jpg"));
    assertThat(store.cover("../" + ID1)).isEmpty();
    Files.write(tmp.resolve("nope.jpg"), new byte[] {9});
    assertThat(store.cover("nope")).isEmpty();
    Files.delete(tmp.resolve("nope.jpg"));

    store.save(song(ID2, "Newer", "2026-12-02T10:00:00Z"), new byte[] {2});
    assertThat(store.cover(ID1)).isEmpty();
    assertThat(tmp).isDirectoryNotContaining("glob:**" + ID1 + "*");
  }

  @Test
  void aSongOlderThanAllTheKeptOnesIsDroppedAtOnce() throws IOException {
    final SongStore store = new SongStore(tmp, 1);
    store.save(song(ID2, "Newer", "2026-12-02T10:00:00Z"), new byte[] {2});
    store.save(song(ID1, "Older", "2026-12-01T10:00:00Z"), new byte[] {1});

    assertThat(store.list()).extracting(Song::title).containsExactly("Newer");
  }

  @Test
  void listIsEmptyBeforeAnySongAndWhenTheFolderIsAFile() throws IOException {
    assertThat(new SongStore(tmp.resolve("none"), 10).list()).isEmpty();
    final Path file = Files.writeString(tmp.resolve("file"), "x");
    assertThat(new SongStore(file, 10).list()).isEmpty();
  }
}
