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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShowStoreTest {

  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

  @TempDir Path dir;

  private static String id(final int n) {
    return "00000000-0000-0000-0000-00000000000" + n;
  }

  private static Show show(final int n) {
    return new Show(id(n), "Show " + n, "", 28.5, 3, n % 2 == 0, NOW.plusSeconds(n));
  }

  private Show keep(final ShowStore store, final int n) throws Exception {
    final Path folder = store.create(id(n));
    Files.write(folder.resolve("audio.mp3"), new byte[] {1});
    Files.write(folder.resolve("slide-0.jpg"), new byte[] {2});
    store.save(show(n));
    return show(n);
  }

  @Test
  void aKeptSlideshowIsFoundWithItsFiles() throws Exception {
    final ShowStore store = new ShowStore(Songs.props("l", "m", dir.toString()));
    final Path shows = dir.resolve("shows");
    assertThat(store.list()).isEmpty();
    assertThat(store.create(id(1))).isEqualTo(shows.resolve(id(1))).isDirectory();
    assertThat(store.find(id(1))).isEmpty();
    final Show kept = keep(store, 1);
    assertThat(store.find(id(1))).contains(kept);
    assertThat(store.file(id(1), "audio.mp3")).contains(shows.resolve(id(1)).resolve("audio.mp3"));
    assertThat(store.file(id(1), "slide-0.jpg")).isPresent();
    assertThat(store.file(id(1), "slide-1.jpg")).isEmpty();
    assertThat(store.file(id(1), "video.mp4")).isEmpty();
    assertThat(store.folder(id(1))).isEqualTo(shows.resolve(id(1)));
  }

  @Test
  void onlyItsOwnIdsBecomePaths() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    keep(store, 1);
    Files.write(dir.resolve("secret.txt"), new byte[] {1});
    assertThat(store.find("../" + dir.getFileName())).isEmpty();
    assertThat(store.find("nope")).isEmpty();
    // A folder that isn't one of ours is not a slideshow, whatever is in it.
    final Path stray = Files.createDirectories(dir.resolve("stray"));
    Files.copy(dir.resolve(id(1)).resolve("show.json"), stray.resolve("show.json"));
    Files.write(stray.resolve("audio.mp3"), new byte[] {1});
    assertThat(store.find("stray")).isEmpty();
    assertThat(store.file("stray", "audio.mp3")).isEmpty();
    assertThat(store.file("..", "secret.txt")).isEmpty();
    assertThat(store.file("nope", "audio.mp3")).isEmpty();
    assertThat(store.file(id(1), "")).isEmpty();
    assertThatThrownBy(() -> store.folder(".."))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("not a slideshow id");
    assertThatThrownBy(() -> store.create("../x")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theNewestAreListedFirstAndTheOldestDroppedPastTheLimit() throws Exception {
    final ShowStore store = new ShowStore(dir, 2);
    keep(store, 1);
    keep(store, 3);
    assertThat(store.list()).containsExactly(show(3), show(1));
    keep(store, 2);
    assertThat(store.list()).containsExactly(show(3), show(2));
    assertThat(dir.resolve(id(1))).doesNotExist();
    // One older than all the kept ones goes at once.
    keep(store, 0);
    assertThat(store.list()).containsExactly(show(3), show(2));
    assertThat(dir.resolve(id(0))).doesNotExist();
  }

  @Test
  void renamingChangesOnlyTheTitle() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    keep(store, 1);
    assertThat(store.rename(id(1), "Renamed")).isTrue();
    final Show was = show(1);
    assertThat(store.find(id(1)))
        .contains(
            new Show(
                was.id(),
                "Renamed",
                was.songId(),
                was.seconds(),
                was.slides(),
                was.painted(),
                was.created()));
    assertThat(store.rename(id(2), "x")).isFalse();
    assertThat(store.find(id(2))).isEmpty();
  }

  @Test
  void removingTakesTheFolderAndAMissingOneIsFine() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    keep(store, 1);
    store.remove(id(1));
    assertThat(dir.resolve(id(1))).doesNotExist();
    assertThat(store.find(id(1))).isEmpty();
    store.remove(id(1));
    assertThat(store.list()).isEmpty();
  }

  @Test
  void uploadsGetFilesOfTheirOwnOutsideEverySlideshow() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    final Path one = store.upload();
    final Path two = store.upload();
    assertThat(one).isRegularFile().isNotEqualTo(two);
    assertThat(one.getParent()).isEqualTo(dir.resolve("tmp"));
    keep(store, 1);
    assertThat(store.list()).containsExactly(show(1));
  }

  @Test
  void whatCantBeReadIsLeftOut() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    keep(store, 1);
    Files.write(
        store.create(id(2)).resolve("show.json"),
        "{not json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    Files.write(dir.resolve("stray.txt"), new byte[] {1});
    assertThat(store.list()).containsExactly(show(1));
    assertThat(store.find(id(2))).isEmpty();
  }

  @Test
  void whatWaitsInTheUploadFolderIsMeasuredAndClearedAtAStart() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    assertThat(store.most()).isEqualTo(3);
    // No folder yet: nothing waits, and there is nothing to clear.
    assertThat(store.waitingBytes()).isZero();
    store.clearUploads();
    Files.write(store.upload(), new byte[700]);
    Files.write(store.upload(), new byte[300]);
    assertThat(store.waitingBytes()).isEqualTo(1000);
    store.clearUploads();
    assertThat(store.waitingBytes()).isZero();
    assertThat(dir.resolve("tmp")).isEmptyDirectory();
  }

  @Test
  void anUploadThatCantBeRemovedIsLeftAndTheRestStillGo() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    final Path stuck = Files.createDirectories(dir.resolve("tmp").resolve("a-folder"));
    Files.write(stuck.resolve("inside"), new byte[1]);
    final Path loose = Files.write(store.upload(), new byte[5]);
    store.clearUploads();
    assertThat(stuck).exists();
    assertThat(loose).doesNotExist();
  }

  @Test
  void whatASlideshowWasMadeFromIsKeptInItsFolderAndGoesWithIt() throws Exception {
    final ShowStore store = new ShowStore(dir, 3);
    keep(store, 1);
    // One made before answers were kept has none.
    assertThat(store.answers(id(1))).isEmpty();
    final ShowAnswers answers =
        new ShowAnswers(
            "Road trip",
            "",
            "memo.m4a",
            "a desert road",
            0,
            "we drove west",
            java.util.List.of("a", "b"));
    store.keep(id(1), answers);
    assertThat(dir.resolve(id(1)).resolve("answers.json")).isRegularFile();
    assertThat(store.answers(id(1))).contains(answers);
    // Nothing else of the slideshow changes, and nothing serves the answers as one of its files.
    assertThat(store.find(id(1))).contains(show(1));
    // Only its own ids become paths.
    Files.createDirectories(dir.resolve("other"));
    Files.copy(
        dir.resolve(id(1)).resolve("answers.json"), dir.resolve("other").resolve("answers.json"));
    assertThat(store.answers("other")).isEmpty();
    assertThat(store.answers("../" + dir.getFileName())).isEmpty();
    // What can't be read is as good as not there.
    Files.write(
        dir.resolve(id(1)).resolve("answers.json"),
        "{not json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThat(store.answers(id(1))).isEmpty();
    store.remove(id(1));
    assertThat(dir.resolve(id(1))).doesNotExist();
    assertThat(store.answers(id(1))).isEmpty();
  }

  @Test
  void keptAnswersDoNotChangeWithTheListTheyWereMadeFrom() {
    final java.util.List<String> scenes = new java.util.ArrayList<>(java.util.List.of("a"));
    final ShowAnswers answers = new ShowAnswers("T", "", "", "", 0, "", scenes);
    scenes.add("b");
    assertThat(answers.scenes()).containsExactly("a");
  }
}
