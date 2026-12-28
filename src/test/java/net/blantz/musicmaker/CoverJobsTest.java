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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import net.blantz.appcommons.testing.DirectExecutorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoverJobsTest {

  private static final String ID = "11111111-2222-3333-4444-555555555555";
  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");

  @TempDir Path dir;

  private final ArtClient art = mock(ArtClient.class);
  private final Media media = mock(Media.class);
  private SongStore store;
  private Song song;
  private CoverJobs covers;

  @BeforeEach
  void setUp() throws Exception {
    store = new SongStore(dir, 10);
    song = new Song(ID, "Dana's \"Day\"", "la", "country", Songs.dana(), NOW);
    store.save(song, new byte[] {1});
    covers = new CoverJobs(art, media, store, new DirectExecutorService());
    when(art.paint(any(), anyString())).thenReturn(new byte[] {9, 9});
    // The fake ffmpeg: writes what it was asked to write.
    doAnswer(
            call -> {
              assertThat(Files.readAllBytes(call.<Path>getArgument(0))).containsExactly(9, 9);
              return Files.write(call.<Path>getArgument(1), new byte[] {5});
            })
        .when(media)
        .writeJpeg(any(), any(), anyInt());
    doAnswer(call -> Files.write(call.<Path>getArgument(3), new byte[] {1, 5}))
        .when(media)
        .withCover(any(), any(), anyString(), any());
  }

  private List<String> files() throws IOException {
    try (var all = Files.list(dir)) {
      return all.map(p -> p.getFileName().toString()).sorted().toList();
    }
  }

  @Test
  void theCoverIsPaintedKeptAndSetIntoTheMp3() throws Exception {
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.NONE);
    covers.start(song);
    verify(art).paint(ArtClient.Kind.COVER, CoverJobs.prompt(song));
    verify(media).writeJpeg(dir.resolve(ID + ".cover.png"), dir.resolve(ID + ".cover.jpg"), 1024);
    verify(media)
        .withCover(
            dir.resolve(ID + ".mp3"),
            dir.resolve(ID + ".cover.jpg"),
            "Dana's \"Day\"",
            dir.resolve(ID + ".cover.mp3"));
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.READY);
    assertThat(Files.readAllBytes(dir.resolve(ID + ".jpg"))).containsExactly(5);
    assertThat(Files.readAllBytes(dir.resolve(ID + ".mp3"))).containsExactly(1, 5);
    assertThat(files()).containsExactly(ID + ".jpg", ID + ".json", ID + ".mp3");
  }

  @Test
  void thePromptHasTheSceneAndTheTitleToLetter() {
    assertThat(CoverJobs.prompt(song))
        .isEqualTo(
            "Album cover art, square. a red kayak on a lake. The title \"Dana's Day\" in elegant"
                + " hand lettering across the top. No other words or letters.");
    final Song plain = new Song(ID, "T", "la", "s", Songs.bare("Dana", "Brian"), NOW);
    assertThat(CoverJobs.prompt(plain))
        .isEqualTo(
            "Album cover art, square. "
                + CoverJobs.PLAIN
                + ". The title \"T\" in elegant hand lettering across the top."
                + " No other words or letters.");
  }

  @Test
  void aCoverThatCantBePaintedLeavesTheSongAsItWas() throws Exception {
    when(art.paint(any(), anyString())).thenThrow(new IOException("art error"));
    covers.start(song);
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.NONE);
    assertThat(files()).containsExactly(ID + ".json", ID + ".mp3");
    assertThat(Files.readAllBytes(dir.resolve(ID + ".mp3"))).containsExactly(1);
    verify(media, never()).writeJpeg(any(), any(), anyInt());
  }

  @Test
  void aFailureSettingTheCoverLeavesNoWorkingFiles() throws Exception {
    doThrow(new IOException("ffmpeg failed"))
        .when(media)
        .withCover(any(), any(), anyString(), any());
    covers.start(song);
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.NONE);
    assertThat(files()).containsExactly(ID + ".json", ID + ".mp3");
    // It can be tried again.
    covers.start(song);
    verify(art, times(2)).paint(any(), anyString());
  }

  @Test
  void aSongDroppedWhileItsCoverWasPaintedGetsNone() throws Exception {
    doAnswer(
            call -> {
              Files.delete(dir.resolve(ID + ".json"));
              Files.delete(dir.resolve(ID + ".mp3"));
              return Files.write(call.<Path>getArgument(3), new byte[] {1, 5});
            })
        .when(media)
        .withCover(any(), any(), anyString(), any());
    covers.start(song);
    assertThat(files()).isEmpty();
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.NONE);
  }

  @Test
  void anInterruptedPaintingStopsAndKeepsTheInterrupt() throws Exception {
    when(art.paint(any(), anyString())).thenThrow(new InterruptedException());
    try {
      covers.start(song);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.NONE);
  }

  @Test
  void aCoverIsPaintedOnceAtATimeAndShutdownStopsTheWork() throws Exception {
    final List<Runnable> queued = new ArrayList<>();
    final ExecutorService later = mock(ExecutorService.class);
    doAnswer(call -> queued.add(call.getArgument(0))).when(later).execute(any());
    final CoverJobs slow = new CoverJobs(art, media, store, later);
    slow.start(song);
    slow.start(song);
    assertThat(queued).hasSize(1);
    assertThat(slow.state(ID)).isEqualTo(CoverJobs.State.PAINTING);
    queued.get(0).run();
    assertThat(slow.state(ID)).isEqualTo(CoverJobs.State.READY);
    slow.shutdown();
    verify(later).shutdownNow();
    new CoverJobs(art, media, store, mock(Safety.class)).shutdown();
  }

  // -- Checked covers: a visitor's from outside (cluster-build#51) --------------------------------

  private final Safety safety = mock(Safety.class);

  private CoverJobs checking() {
    return new CoverJobs(art, media, store, safety, new DirectExecutorService());
  }

  @Test
  void aCheckedCoverIsLookedAtBeforeItIsKept() throws Exception {
    final CoverJobs checked = checking();
    checked.start(song, true);
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(art, safety, media);
    order.verify(art).paint(ArtClient.Kind.COVER, CoverJobs.prompt(song));
    order.verify(safety).result(new byte[] {9, 9});
    order.verify(media).writeJpeg(any(), any(), anyInt());
    assertThat(checked.state(ID)).isEqualTo(CoverJobs.State.READY);
  }

  @Test
  void aRefusedCoverLeavesTheSongWithoutOne() throws Exception {
    doThrow(new Safety.Refused(Safety.RESULT_REFUSED)).when(safety).result(any());
    final CoverJobs checked = checking();
    checked.start(song, true);
    assertThat(checked.state(ID)).isEqualTo(CoverJobs.State.NONE);
    verify(media, never()).writeJpeg(any(), any(), anyInt());
    verify(media, never()).withCover(any(), any(), anyString(), any());
    // Nothing of the picture is left on disk, and the song is as it was.
    assertThat(files()).containsExactly(ID + ".json", ID + ".mp3");
    assertThat(Files.readAllBytes(dir.resolve(ID + ".mp3"))).containsExactly(1);
  }

  @Test
  void anUncheckedCoverIsNotLookedAtEvenWhereSafetyIs() throws Exception {
    final CoverJobs checked = checking();
    checked.start(song, false);
    checked.start(song);
    org.mockito.Mockito.verifyNoInteractions(safety);
    verify(art, times(2)).paint(any(), anyString());
    // Asked to check where there is no safety, a cover is painted as an unchecked one.
    covers.start(song, true);
    verify(art, times(3)).paint(any(), anyString());
    assertThat(covers.state(ID)).isEqualTo(CoverJobs.State.READY);
  }

  @Test
  void anInstrumentalsCoverTakesItsMoodFromTheFeelingAskedFor() {
    final Song asked =
        new Song(
            ID,
            "Morning",
            "",
            "s",
            SongRequest.instrumental("Morning", "Calm and Peaceful", "a red kayak", "", "", ""),
            NOW);
    assertThat(CoverJobs.prompt(asked))
        .isEqualTo(
            "Album cover art, square. a red kayak. The mood is calm and peaceful. The title"
                + " \"Morning\" in elegant hand lettering across the top. No other words or"
                + " letters.");
    final Song left =
        new Song(
            ID,
            "Morning",
            "",
            "s",
            SongRequest.instrumental("Morning", "Joyful", "", "", "", ""),
            NOW);
    assertThat(CoverJobs.prompt(left))
        .isEqualTo(
            "Album cover art, square. "
                + CoverJobs.WORDLESS
                + ". The mood is joyful. The title \"Morning\" in elegant hand lettering across the"
                + " top. No other words or letters.");
  }
}
