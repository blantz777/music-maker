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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.blantz.appcommons.testing.DirectExecutorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShowJobsTest {

  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
  private static final String SONG = "11111111-2222-3333-4444-555555555555";

  @TempDir Path dir;

  private final Media media = mock(Media.class);
  private final ScenePlanner planner = mock(ScenePlanner.class);
  private final Transcriber transcriber = mock(Transcriber.class);
  private final ArtClient art = mock(ArtClient.class);
  private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
  private final Clock clock =
      new Clock() {
        @Override
        public Instant instant() {
          return now.get();
        }

        @Override
        public java.time.ZoneId getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final java.time.ZoneId zone) {
          return this;
        }
      };
  private final List<ShowJobs.Job> seen = new ArrayList<>();
  private MusicMakerProperties props;
  private SongStore songs;
  private ShowStore store;
  private ShowJobs jobs;

  @BeforeEach
  void setUp() throws Exception {
    props = Songs.props("l", "m", dir.toString());
    songs = new SongStore(dir.resolve("songs"), 10);
    store = new ShowStore(dir.resolve("shows"), 3);
    jobs = jobs(new DirectExecutorService());
    when(media.seconds(any())).thenReturn(100.0);
    // The fake ffmpeg writes what it is asked to write, and each step sees the job as it stands.
    doAnswer(call -> Files.write(call.<Path>getArgument(1), new byte[] {3}))
        .when(media)
        .writeMp3(any(), any(), anyLong());
    doAnswer(
            call -> {
              final Path out = call.getArgument(1);
              jobs.get(out.getParent().getFileName().toString()).ifPresent(seen::add);
              return Files.write(out, Files.readAllBytes(call.<Path>getArgument(0)));
            })
        .when(media)
        .writeJpeg(any(), any(), anyInt());
    doAnswer(call -> Files.write(call.<Path>getArgument(3), new byte[] {4}))
        .when(media)
        .video(any(), any(), any(), any());
    when(transcriber.words(any())).thenReturn("");
    when(art.paint(any(), anyString()))
        .thenAnswer(
            call -> call.<String>getArgument(1).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  private ShowJobs jobs(final ExecutorService executor) {
    return new ShowJobs(props, songs, store, media, planner, art, transcriber, executor, clock);
  }

  private Path upload(final String name, final int content) throws IOException {
    return Files.write(
        Files.createDirectories(dir.resolve("up")).resolve(name), new byte[] {(byte) content});
  }

  private Song song() throws IOException {
    final Song song = new Song(SONG, "Dana's Day", "[Verse 1]\nOh Dana", "s", Songs.dana(), NOW);
    songs.save(song, new byte[] {8});
    return song;
  }

  @Test
  void anUploadedRecordingWithPhotosBecomesASlideshow() throws Exception {
    final Path audio = upload("memo.m4a", 1);
    final List<Path> photos = List.of(upload("a.jpg", 10), upload("b.jpg", 11));
    final String id = jobs.submit(new ShowJobs.Request("Road trip", "", audio, "", photos));

    final Path folder = dir.resolve("shows").resolve(id);
    verify(media).writeMp3(audio, folder.resolve("audio.mp3"), 601);
    verify(media).seconds(folder.resolve("audio.mp3"));
    verify(media).writeJpeg(photos.get(0), folder.resolve("slide-0.jpg"), 1920);
    verify(media).writeJpeg(photos.get(1), folder.resolve("slide-1.jpg"), 1920);
    assertThat(Files.readAllBytes(folder.resolve("slide-1.jpg"))).containsExactly(11);
    assertThat(seen)
        .containsExactly(
            new ShowJobs.Job(id, ShowJobs.Stage.PICTURES, "Road trip", 0, 2, null, null),
            new ShowJobs.Job(id, ShowJobs.Stage.PICTURES, "Road trip", 1, 2, null, null));
    final Show kept = new Show(id, "Road trip", "", 100.0, 2, false, NOW);
    assertThat(store.find(id)).contains(kept);
    // What it was made from is kept with it; photos are neither heard nor planned.
    assertThat(store.answers(id))
        .contains(new ShowAnswers("Road trip", "", "", "", 2, "", List.of()));
    assertThat(jobs.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.DONE, "Road trip", 2, 2, null, NOW));
    // The uploads are gone once they are used.
    assertThat(audio).doesNotExist();
    assertThat(photos.get(0)).doesNotExist();
    assertThat(photos.get(1)).doesNotExist();
    verify(planner, never()).plan(anyString(), anyString(), anyString(), anyInt());
    verify(art, never()).paint(any(), anyString());
  }

  @Test
  void aSongsSlideshowIsPaintedFromItsLyricsWithItsCoverFirst() throws Exception {
    song();
    Files.write(songs.file(SONG, "jpg"), new byte[] {7});
    when(planner.plan("Dana's Day", "[Verse 1]\nOh Dana", "", 5)).thenReturn(List.of("one", "two"));
    final String id = jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));

    final Path folder = dir.resolve("shows").resolve(id);
    assertThat(Files.readAllBytes(folder.resolve("audio.mp3"))).containsExactly(8);
    assertThat(Files.readAllBytes(folder.resolve("slide-0.jpg"))).containsExactly(7);
    assertThat(Files.readAllBytes(folder.resolve("slide-1.jpg"))).asString().isEqualTo("one");
    assertThat(Files.readAllBytes(folder.resolve("slide-2.jpg"))).asString().isEqualTo("two");
    assertThat(folder.resolve("scenes.txt")).hasContent("Asked: \none\ntwo");
    // The title is kept as it was asked for (none: the song's was taken), with the scenes painted.
    assertThat(store.answers(id))
        .contains(new ShowAnswers("", SONG, "", "", 0, "", List.of("one", "two")));
    verify(art).paint(ArtClient.Kind.SLIDE, "one");
    verify(art).paint(ArtClient.Kind.SLIDE, "two");
    verify(media).writeJpeg(folder.resolve("painting.png"), folder.resolve("slide-1.jpg"), 1920);
    assertThat(folder.resolve("painting.png")).doesNotExist();
    assertThat(seen)
        .containsExactly(
            new ShowJobs.Job(id, ShowJobs.Stage.PICTURES, "Dana's Day", 1, 3, null, null),
            new ShowJobs.Job(id, ShowJobs.Stage.PICTURES, "Dana's Day", 2, 3, null, null));
    assertThat(store.find(id)).contains(new Show(id, "Dana's Day", SONG, 100.0, 3, true, NOW));
    verify(media, never()).writeMp3(any(), any(), anyLong());
  }

  @Test
  void anUploadIsPaintedFromItsDescriptionAndNamedSlideshow() throws Exception {
    when(planner.plan("Slideshow", "a desert road", "", 5)).thenReturn(List.of("one"));
    final String id =
        jobs.submit(new ShowJobs.Request("", "", upload("a.mp3", 1), "a desert road", List.of()));
    assertThat(store.find(id)).contains(new Show(id, "Slideshow", "", 100.0, 1, true, NOW));
    assertThat(seen)
        .containsExactly(
            new ShowJobs.Job(id, ShowJobs.Stage.PICTURES, "Slideshow", 0, 1, null, null));
    // A song without a cover starts with a painted picture too, and a given title stands.
    song();
    when(planner.plan("Mine", "[Verse 1]\nOh Dana", "", 5)).thenReturn(List.of("one"));
    final String second = jobs.submit(new ShowJobs.Request("Mine", SONG, null, "", List.of()));
    assertThat(store.find(second)).contains(new Show(second, "Mine", SONG, 100.0, 1, true, NOW));
  }

  @Test
  void anUploadWithoutADescriptionIsPaintedFromTheWordsHeardInIt() throws Exception {
    final String words = "we grew up in Ohio on a squeaky bunk";
    when(transcriber.words(any()))
        .thenAnswer(
            call -> {
              final Path audio = call.getArgument(0);
              assertThat(audio).hasFileName("audio.mp3").exists();
              jobs.get(audio.getParent().getFileName().toString()).ifPresent(seen::add);
              return words;
            });
    when(planner.plan("Slideshow", words, "", 5)).thenReturn(List.of("one"));
    final String id = jobs.submit(new ShowJobs.Request("", "", upload("a.mp3", 1), "", List.of()));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    assertThat(seen.get(0))
        .isEqualTo(new ShowJobs.Job(id, ShowJobs.Stage.WORDS, "Slideshow", 0, 0, null, null));
    assertThat(store.find(id).orElseThrow().slides()).isEqualTo(1);
    assertThat(store.answers(id))
        .contains(new ShowAnswers("", "", "", "", 0, words, List.of("one")));
  }

  @Test
  void aRecordingWithTooFewWordsOrOneThatCantBeHeardIsPaintedFromItsTitle() throws Exception {
    when(planner.plan("Waltz", ShowJobs.NO_WORDS, "", 5)).thenReturn(List.of("one"));
    when(transcriber.words(any())).thenReturn("one two three four  five six\nseven");
    final String few =
        jobs.submit(new ShowJobs.Request("Waltz", "", upload("a.mp3", 1), "", List.of()));
    assertThat(jobs.get(few).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    when(transcriber.words(any())).thenThrow(new IOException("down"));
    final String down =
        jobs.submit(new ShowJobs.Request("Waltz", "", upload("b.mp3", 1), "", List.of()));
    assertThat(jobs.get(down).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    verify(planner, times(2)).plan("Waltz", ShowJobs.NO_WORDS, "", 5);
    // Eight words are enough.
    final String eight = "one two three four five six seven eight";
    when(planner.plan("Waltz", eight, "", 5)).thenReturn(List.of("one"));
    doReturn(eight).when(transcriber).words(any());
    final String heard =
        jobs.submit(new ShowJobs.Request("Waltz", "", upload("c.mp3", 1), "", List.of()));
    assertThat(jobs.get(heard).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    verify(planner).plan("Waltz", eight, "", 5);
  }

  @Test
  void aDescribedUploadIsPaintedFromItsWordsWithTheDescriptionAsWishes() throws Exception {
    final String words = "we grew up in Ohio on a squeaky bunk";
    when(transcriber.words(any())).thenReturn(words);
    when(planner.plan("Slideshow", words, "paper cut-outs", 5)).thenReturn(List.of("one"));
    final String id =
        jobs.submit(new ShowJobs.Request("", "", upload("a.mp3", 1), "paper cut-outs", List.of()));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    verify(planner).plan("Slideshow", words, "paper cut-outs", 5);
  }

  @Test
  void aSongIsPaintedFromItsLyricsWithTheDescriptionAsWishes() throws Exception {
    song();
    when(planner.plan("Dana's Day", "[Verse 1]\nOh Dana", "short blond hair", 5))
        .thenReturn(List.of("one"));
    final String id =
        jobs.submit(new ShowJobs.Request("", SONG, null, "short blond hair", List.of()));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    verify(planner).plan("Dana's Day", "[Verse 1]\nOh Dana", "short blond hair", 5);
  }

  @Test
  void aSongOrAnUploadWithPhotosIsNotListenedTo() throws Exception {
    song();
    when(planner.plan(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of("one"));
    jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));
    jobs.submit(new ShowJobs.Request("", "", upload("b.mp3", 1), "", List.of(upload("a.jpg", 2))));
    verifyNoInteractions(transcriber);
  }

  @Test
  void listeningThatIsInterruptedFailsTheJob() throws Exception {
    when(transcriber.words(any())).thenThrow(new InterruptedException());
    final String id = jobs.submit(new ShowJobs.Request("", "", upload("a.mp3", 1), "", List.of()));
    assertThat(Thread.interrupted()).isTrue();
    assertThat(jobs.get(id).orElseThrow().error()).isEqualTo(ShowJobs.NO_ART);
  }

  @Test
  void onePictureIsPaintedForAboutEveryTwentySecondsWithinLimits() {
    assertThat(ShowJobs.pictures(10, 8)).isEqualTo(4);
    assertThat(ShowJobs.pictures(89, 8)).isEqualTo(4);
    assertThat(ShowJobs.pictures(90, 8)).isEqualTo(5);
    assertThat(ShowJobs.pictures(120, 8)).isEqualTo(6);
    assertThat(ShowJobs.pictures(600, 8)).isEqualTo(8);
    assertThat(ShowJobs.pictures(600, 2)).isEqualTo(4);
  }

  @Test
  void photosThatCantBeReadAreLeftOutAndNoneAtAllIsAnError() throws Exception {
    final Path bad = upload("bad.heic", 1);
    final Path good = upload("good.jpg", 2);
    doThrow(new IOException("ffmpeg failed")).when(media).writeJpeg(eq(bad), any(), anyInt());
    final String id =
        jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(bad, good)));
    assertThat(store.find(id)).contains(new Show(id, "T", "", 100.0, 1, false, NOW));
    assertThat(Files.readAllBytes(dir.resolve("shows").resolve(id).resolve("slide-0.jpg")))
        .containsExactly(2);

    final Path only = upload("only.heic", 1);
    doThrow(new IOException("ffmpeg failed")).when(media).writeJpeg(eq(only), any(), anyInt());
    final String failed =
        jobs.submit(new ShowJobs.Request("T", "", upload("b.mp3", 1), "", List.of(only)));
    assertThat(jobs.get(failed))
        .contains(
            new ShowJobs.Job(failed, ShowJobs.Stage.ERROR, "T", 0, 0, ShowJobs.NO_PHOTOS, NOW));
    assertThat(dir.resolve("shows").resolve(failed)).doesNotExist();
    assertThat(only).doesNotExist();
  }

  @Test
  void aRecordingLongerThanASlideshowIsMadeForIsRefusedWithASentence() throws Exception {
    // Ten minutes at most here; exactly that is fine.
    when(media.seconds(any())).thenReturn(600.5);
    final Path audio = upload("lecture.mp3", 1);
    final Path photo = upload("a.jpg", 2);
    final String id = jobs.submit(new ShowJobs.Request("T", "", audio, "", List.of(photo)));
    assertThat(jobs.get(id))
        .contains(
            new ShowJobs.Job(
                id,
                ShowJobs.Stage.ERROR,
                "T",
                0,
                0,
                "That recording is longer than 10 minutes. Please use a shorter one.",
                NOW));
    assertThat(dir.resolve("shows").resolve(id)).doesNotExist();
    assertThat(audio).doesNotExist();
    assertThat(store.list()).isEmpty();

    when(media.seconds(any())).thenReturn(600.0);
    final String fits =
        jobs.submit(
            new ShowJobs.Request("T", "", upload("b.mp3", 1), "", List.of(upload("b.jpg", 2))));
    assertThat(jobs.get(fits).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
  }

  @Test
  void aKeptSongIsNeverTooLong() throws Exception {
    song();
    when(media.seconds(any())).thenReturn(9999.0);
    final String id =
        jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of(upload("a.jpg", 2))));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
  }

  @Test
  void audioThatCantBeReadOrIsMissingIsAnError() throws Exception {
    doThrow(new IOException("ffmpeg failed")).when(media).writeMp3(any(), any(), anyLong());
    final Path audio = upload("notes.txt", 1);
    final Path photo = upload("a.jpg", 2);
    final String id = jobs.submit(new ShowJobs.Request("T", "", audio, "", List.of(photo)));
    assertThat(jobs.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.ERROR, "T", 0, 0, ShowJobs.NO_AUDIO, NOW));
    assertThat(audio).doesNotExist();
    assertThat(photo).doesNotExist();
    assertThat(store.list()).isEmpty();

    // A song that is gone, and no upload either.
    final String gone = jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));
    assertThat(jobs.get(gone).orElseThrow().error()).isEqualTo(ShowJobs.NO_AUDIO);
    assertThat(jobs.get(gone).orElseThrow().title()).isEmpty();
  }

  @Test
  void neitherASongNorAnUploadIsAnError() throws Exception {
    final String id = jobs.submit(new ShowJobs.Request("T", "", null, "x", List.of()));
    assertThat(jobs.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.ERROR, "T", 0, 0, ShowJobs.NO_AUDIO, NOW));
    verify(media, never()).writeMp3(any(), any(), anyLong());
  }

  @Test
  void aPaintedSlideshowAloneGoesStraightThroughTheLine() throws Exception {
    song();
    final List<ShowJobs.Ahead> ahead = new ArrayList<>();
    when(planner.plan(anyString(), anyString(), anyString(), anyInt()))
        .thenAnswer(
            call -> {
              final String id;
              try (java.util.stream.Stream<Path> folders = Files.list(dir.resolve("shows"))) {
                id = folders.findFirst().orElseThrow().getFileName().toString();
              }
              jobs.get(id).ifPresent(seen::add);
              ahead.add(jobs.ahead(id));
              return List.of("one");
            });
    final String id = jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));
    assertThat(seen.get(0))
        .isEqualTo(new ShowJobs.Job(id, ShowJobs.Stage.WAITING, "Dana's Day", 0, 0, null, null));
    assertThat(ahead).containsExactly(new ShowJobs.Ahead(0, 0));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
    // One that failed has left the line too.
    when(art.paint(any(), anyString())).thenThrow(new IOException("down"));
    final String failed = jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));
    assertThat(jobs.get(failed).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.ERROR);
    doReturn(new byte[] {1}).when(art).paint(any(), anyString());
    final String next = jobs.submit(new ShowJobs.Request("", SONG, null, "", List.of()));
    assertThat(jobs.get(next).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
  }

  /** Waits, briefly, for something another thread does. */
  private static void until(final java.util.function.BooleanSupplier done) throws Exception {
    for (int i = 0; i < 500 && !done.getAsBoolean(); i++) Thread.sleep(10);
    assertThat(done.getAsBoolean()).isTrue();
  }

  @Test
  void paintedSlideshowsArePaintedOneAtATimeInTheOrderTheyCame() throws Exception {
    song();
    jobs = jobs(Executors.newVirtualThreadPerTaskExecutor());
    when(planner.plan("First", "[Verse 1]\nOh Dana", "", 5)).thenReturn(List.of("a1", "a2"));
    when(planner.plan("Second", "[Verse 1]\nOh Dana", "", 5)).thenReturn(List.of("b1"));
    // Every picture takes half a minute, and waits to be let through.
    final Semaphore asked = new Semaphore(0);
    final Semaphore go = new Semaphore(0);
    when(art.paint(any(), anyString()))
        .thenAnswer(
            call -> {
              asked.release();
              go.acquire();
              now.updateAndGet(t -> t.plusSeconds(30));
              return new byte[] {1};
            });
    try {
      final String first = jobs.submit(new ShowJobs.Request("First", SONG, null, "", List.of()));
      assertThat(asked.tryAcquire(5, TimeUnit.SECONDS)).isTrue();
      final String second = jobs.submit(new ShowJobs.Request("Second", SONG, null, "", List.of()));
      // Five pictures were expected of the first; until one is timed, each counts as 50 seconds.
      until(() -> jobs.ahead(second).equals(new ShowJobs.Ahead(1, 250)));
      assertThat(jobs.get(second))
          .contains(new ShowJobs.Job(second, ShowJobs.Stage.WAITING, "Second", 0, 0, null, null));
      assertThat(jobs.ahead(first)).isEqualTo(new ShowJobs.Ahead(0, 0));
      verify(planner, never()).plan(eq("Second"), anyString(), anyString(), anyInt());

      go.release();
      assertThat(asked.tryAcquire(5, TimeUnit.SECONDS)).isTrue();
      // One painted in 30 seconds, four to go.
      assertThat(jobs.ahead(second)).isEqualTo(new ShowJobs.Ahead(1, 120));

      go.release();
      assertThat(asked.tryAcquire(5, TimeUnit.SECONDS)).isTrue();
      assertThat(jobs.get(first).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.DONE);
      assertThat(jobs.ahead(second)).isEqualTo(new ShowJobs.Ahead(0, 0));
      go.release();
      until(() -> jobs.get(second).orElseThrow().stage() == ShowJobs.Stage.DONE);
      final org.mockito.InOrder order = org.mockito.Mockito.inOrder(art, planner);
      order.verify(art).paint(ArtClient.Kind.SLIDE, "a2");
      order.verify(planner).plan(eq("Second"), anyString(), anyString(), anyInt());
      order.verify(art).paint(ArtClient.Kind.SLIDE, "b1");
    } finally {
      jobs.shutdown();
    }
  }

  @Test
  void aSlideshowStoppedWhileWaitingFails() throws Exception {
    song();
    jobs = jobs(Executors.newVirtualThreadPerTaskExecutor());
    when(planner.plan(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of("one"));
    final Semaphore asked = new Semaphore(0);
    when(art.paint(any(), anyString()))
        .thenAnswer(
            call -> {
              asked.release();
              new Semaphore(0).acquire();
              return new byte[] {1};
            });
    final String first = jobs.submit(new ShowJobs.Request("First", SONG, null, "", List.of()));
    assertThat(asked.tryAcquire(5, TimeUnit.SECONDS)).isTrue();
    final String second = jobs.submit(new ShowJobs.Request("Second", SONG, null, "", List.of()));
    until(() -> jobs.ahead(second).shows() == 1);
    jobs.shutdown();
    until(() -> jobs.get(second).orElseThrow().stage() == ShowJobs.Stage.ERROR);
    until(() -> jobs.get(first).orElseThrow().stage() == ShowJobs.Stage.ERROR);
    assertThat(jobs.get(second).orElseThrow().error()).isEqualTo(ShowJobs.NO_ART);
    verify(planner, times(1)).plan(anyString(), anyString(), anyString(), anyInt());
  }

  @Test
  void aSlideshowLetThroughAfterTheStopPlansNothing() throws Exception {
    song();
    // Runs the job where it is submitted, and says it was stopped by the time its turn comes.
    final ExecutorService stopped = mock(ExecutorService.class);
    doAnswer(
            call -> {
              call.<Runnable>getArgument(0).run();
              return null;
            })
        .when(stopped)
        .execute(any());
    when(stopped.isShutdown()).thenReturn(true);
    try {
      final ShowJobs halted = jobs(stopped);
      final String id = halted.submit(new ShowJobs.Request("First", SONG, null, "", List.of()));
      assertThat(halted.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.ERROR);
      assertThat(halted.get(id).orElseThrow().error()).isEqualTo(ShowJobs.NO_ART);
      assertThat(halted.ahead(id)).isEqualTo(new ShowJobs.Ahead(0, 0));
      verify(planner, never()).plan(anyString(), anyString(), anyString(), anyInt());
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void aDeletedSlideshowsJobIsForgotten() throws Exception {
    final String id =
        jobs.submit(
            new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    store.remove(id);
    assertThat(jobs.get(id)).isPresent();
    jobs.forget(id);
    assertThat(jobs.get(id)).isEmpty();
  }

  @Test
  void picturesThatCantBePaintedAreAnError() throws Exception {
    when(planner.plan(anyString(), anyString(), anyString(), anyInt()))
        .thenThrow(new IllegalStateException());
    final String id =
        jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "x", List.of()));
    assertThat(jobs.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.ERROR, "T", 0, 0, ShowJobs.NO_ART, NOW));
  }

  @Test
  void anInterruptedJobFailsAndKeepsTheInterrupt() throws Exception {
    when(media.seconds(any())).thenThrow(new InterruptedException("stopped"));
    try {
      final String id =
          jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "x", List.of()));
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
      assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.ERROR);
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void aJobIsSeenWhileItRunsAndForgottenAnHourAfterItEnds() throws Exception {
    final List<Runnable> queued = new ArrayList<>();
    final ExecutorService later = mock(ExecutorService.class);
    doAnswer(call -> queued.add(call.getArgument(0))).when(later).execute(any());
    final ShowJobs slow = jobs(later);
    final String id =
        slow.submit(
            new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    assertThat(slow.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.AUDIO, "T", 0, 0, null, null));
    assertThat(slow.get("nope")).isEmpty();
    queued.get(0).run();
    doThrow(new IOException("x")).when(media).writeMp3(any(), any(), anyLong());
    final String failed =
        slow.submit(new ShowJobs.Request("F", "", upload("b.mp3", 1), "x", List.of()));
    queued.get(1).run();

    now.set(NOW.plus(ShowJobs.RETENTION));
    slow.submit(new ShowJobs.Request("U", "", null, "", List.of()));
    assertThat(slow.get(failed)).isPresent();
    now.set(NOW.plus(ShowJobs.RETENTION).plusSeconds(1));
    slow.submit(new ShowJobs.Request("U", "", null, "", List.of()));
    assertThat(slow.get(failed)).isEmpty();
    // The kept slideshow is still found, from disk; running jobs stay.
    assertThat(slow.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.DONE, "T", 1, 1, null, NOW));
    assertThat(queued).hasSize(4);
    slow.shutdown();
    verify(later).shutdownNow();
    jobs(new DirectExecutorService()).shutdown();
    new ShowJobs(props, songs, store, media, planner, art, transcriber, mock(Safety.class))
        .shutdown();
  }

  @Test
  void theVideoIsMadeOnceFromThePicturesAndTheAudio() throws Exception {
    final String id =
        jobs.submit(
            new ShowJobs.Request(
                "T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2), upload("b.jpg", 3))));
    final Path folder = dir.resolve("shows").resolve(id);
    assertThat(jobs.video(id)).isEqualTo(ShowJobs.Video.NONE);
    assertThat(jobs.film("nope")).isFalse();
    assertThat(jobs.film(id)).isTrue();
    verify(media)
        .video(
            List.of(folder.resolve("slide-0.jpg"), folder.resolve("slide-1.jpg")),
            Timeline.of(100.0, 2),
            folder.resolve("audio.mp3"),
            folder.resolve("video.part"));
    assertThat(jobs.video(id)).isEqualTo(ShowJobs.Video.READY);
    assertThat(Files.readAllBytes(folder.resolve("video.mp4"))).containsExactly(4);
    assertThat(folder.resolve("video.part")).doesNotExist();
    assertThat(jobs.film(id)).isTrue();
    verify(media, times(1)).video(any(), any(), any(), any());
  }

  @Test
  void aVideoThatFailsCanBeAskedForAgain() throws Exception {
    final String id =
        jobs.submit(
            new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    final Path folder = dir.resolve("shows").resolve(id);
    doAnswer(
            call -> {
              Files.write(call.<Path>getArgument(3), new byte[] {4});
              throw new IOException("ffmpeg failed");
            })
        .when(media)
        .video(any(), any(), any(), any());
    assertThat(jobs.film(id)).isTrue();
    assertThat(jobs.video(id)).isEqualTo(ShowJobs.Video.NONE);
    assertThat(folder.resolve("video.part")).doesNotExist();
    doThrow(new InterruptedException()).when(media).video(any(), any(), any(), any());
    try {
      jobs.film(id);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
    assertThat(jobs.video(id)).isEqualTo(ShowJobs.Video.NONE);
    verify(media, times(2)).video(any(), any(), any(), any());
  }

  @Test
  void aVideoBeingMadeIsNotStartedTwice() throws Exception {
    final String id =
        jobs.submit(
            new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    final List<Runnable> queued = new ArrayList<>();
    final ExecutorService later = mock(ExecutorService.class);
    doAnswer(call -> queued.add(call.getArgument(0))).when(later).execute(any());
    final ShowJobs slow = jobs(later);
    assertThat(slow.film(id)).isTrue();
    assertThat(slow.video(id)).isEqualTo(ShowJobs.Video.MAKING);
    assertThat(slow.film(id)).isTrue();
    assertThat(queued).hasSize(1);
    queued.get(0).run();
    assertThat(slow.video(id)).isEqualTo(ShowJobs.Video.READY);
  }

  @Test
  void aSlideshowIsInTheMakingUntilItIsKeptOrFails() throws Exception {
    final List<Runnable> queued = new ArrayList<>();
    final ExecutorService later = mock(ExecutorService.class);
    doAnswer(call -> queued.add(call.getArgument(0))).when(later).execute(any());
    final ShowJobs slow = jobs(later);
    final String first =
        slow.submit(
            new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    final String second = slow.submit(new ShowJobs.Request("T", "", null, "", List.of()));
    assertThat(slow.unfinished()).containsExactlyInAnyOrder(first, second);
    queued.get(0).run();
    assertThat(slow.unfinished()).containsExactly(second);
    // The second has no audio and fails.
    queued.get(1).run();
    assertThat(slow.unfinished()).isEmpty();
  }

  @Test
  void theVideosAskedForAreCountedUntilEachIsMade() throws Exception {
    final String a =
        jobs.submit(
            new ShowJobs.Request("A", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    final String b =
        jobs.submit(
            new ShowJobs.Request("B", "", upload("b.mp3", 1), "", List.of(upload("b.jpg", 2))));
    final List<Runnable> queued = new ArrayList<>();
    final ExecutorService later = mock(ExecutorService.class);
    doAnswer(call -> queued.add(call.getArgument(0))).when(later).execute(any());
    final ShowJobs slow = jobs(later);
    assertThat(slow.filming()).isZero();
    slow.film(a);
    slow.film(b);
    assertThat(slow.filming()).isEqualTo(2);
    queued.get(0).run();
    assertThat(slow.filming()).isEqualTo(1);
    queued.get(1).run();
    assertThat(slow.filming()).isZero();
  }

  @Test
  void oneVideoIsMadeAtATime() throws Exception {
    final String a =
        jobs.submit(
            new ShowJobs.Request("A", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 2))));
    final String b =
        jobs.submit(
            new ShowJobs.Request("B", "", upload("b.mp3", 1), "", List.of(upload("b.jpg", 2))));
    final java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
    final java.util.concurrent.CountDownLatch finish = new java.util.concurrent.CountDownLatch(1);
    final java.util.concurrent.atomic.AtomicInteger together =
        new java.util.concurrent.atomic.AtomicInteger();
    final java.util.concurrent.atomic.AtomicInteger most =
        new java.util.concurrent.atomic.AtomicInteger();
    doAnswer(
            call -> {
              most.accumulateAndGet(together.incrementAndGet(), Math::max);
              started.countDown();
              finish.await();
              together.decrementAndGet();
              return Files.write(call.<Path>getArgument(3), new byte[] {4});
            })
        .when(media)
        .video(any(), any(), any(), any());
    try (ExecutorService threads =
        java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      final ShowJobs real = jobs(threads);
      real.film(a);
      real.film(b);
      assertThat(started.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      // The other one is asked for and waits its turn.
      Thread.sleep(100);
      assertThat(real.filming()).isEqualTo(2);
      assertThat(together.get()).isEqualTo(1);
      finish.countDown();
    }
    assertThat(most.get()).isEqualTo(1);
    verify(media, times(2)).video(any(), any(), any(), any());
  }

  // -- Checked slideshows: a visitor's from outside (cluster-build#51) ----------------------------

  private final Safety safety = mock(Safety.class);

  private ShowJobs checking() {
    return new ShowJobs(
        props,
        songs,
        store,
        media,
        planner,
        art,
        transcriber,
        safety,
        new DirectExecutorService(),
        clock);
  }

  /** The slides in place in the only slideshow's folder, by name. */
  private List<String> slides() throws IOException {
    try (var all = Files.walk(dir.resolve("shows"))) {
      return all.map(p -> p.getFileName().toString())
          .filter(n -> n.startsWith("slide-"))
          .sorted()
          .toList();
    }
  }

  @Test
  void aCheckedPhotoIsLookedAtBeforeItTakesItsPlaceAsASlide() throws Exception {
    final List<List<String>> inPlace = new ArrayList<>();
    doAnswer(
            call -> {
              inPlace.add(slides());
              return null;
            })
        .when(safety)
        .photo(any());
    final List<Path> photos = List.of(upload("a.jpg", 10), upload("b.jpg", 11));
    jobs = checking();
    final String id =
        jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "", photos), true);
    final Path folder = dir.resolve("shows").resolve(id);
    // Each photo is looked at as the slide it became, while nothing serves it yet.
    verify(media).writeJpeg(photos.get(0), folder.resolve(ShowJobs.UNSEEN), 1920);
    verify(media).writeJpeg(photos.get(1), folder.resolve(ShowJobs.UNSEEN), 1920);
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(safety);
    order.verify(safety).photo(new byte[] {10});
    order.verify(safety).photo(new byte[] {11});
    assertThat(inPlace).containsExactly(List.of(), List.of("slide-0.jpg"));
    assertThat(Files.readAllBytes(folder.resolve("slide-0.jpg"))).containsExactly(10);
    assertThat(Files.readAllBytes(folder.resolve("slide-1.jpg"))).containsExactly(11);
    assertThat(folder.resolve(ShowJobs.UNSEEN)).doesNotExist();
    assertThat(store.find(id)).contains(new Show(id, "T", "", 100.0, 2, false, NOW));
    verify(safety, never()).result(any());
  }

  @Test
  void aRefusedPhotoEndsTheSlideshowWithItsSentenceAndKeepsNothing() throws Exception {
    doThrow(new Safety.Refused(Safety.PHOTO_REFUSED)).when(safety).photo(new byte[] {11});
    final Path audio = upload("a.mp3", 1);
    final List<Path> photos =
        List.of(upload("a.jpg", 10), upload("b.jpg", 11), upload("c.jpg", 12));
    jobs = checking();
    final String id = jobs.submit(new ShowJobs.Request("T", "", audio, "", photos), true);
    assertThat(jobs.get(id))
        .contains(new ShowJobs.Job(id, ShowJobs.Stage.ERROR, "T", 0, 0, Safety.PHOTO_REFUSED, NOW));
    assertThat(store.find(id)).isEmpty();
    assertThat(dir.resolve("shows").resolve(id)).doesNotExist();
    // The photos after it are not looked at, and the uploads are gone.
    verify(safety, never()).photo(new byte[] {12});
    assertThat(audio).doesNotExist();
    for (final Path photo : photos) assertThat(photo).doesNotExist();
  }

  @Test
  void aCheckedPhotoThatCantBeReadIsLeftOutUnseen() throws Exception {
    final List<Path> photos = List.of(upload("a.txt", 10), upload("b.jpg", 11));
    doThrow(new IOException("not a picture"))
        .when(media)
        .writeJpeg(eq(photos.get(0)), any(), anyInt());
    jobs = checking();
    final String id =
        jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "", photos), true);
    verify(safety, times(1)).photo(any());
    verify(safety).photo(new byte[] {11});
    assertThat(store.find(id).orElseThrow().slides()).isEqualTo(1);
    assertThat(Files.readAllBytes(dir.resolve("shows").resolve(id).resolve("slide-0.jpg")))
        .containsExactly(11);
  }

  @Test
  void aCheckedPaintedPictureIsLookedAtBeforeItIsWritten() throws Exception {
    final List<List<String>> inPlace = new ArrayList<>();
    doAnswer(
            call -> {
              inPlace.add(slides());
              return null;
            })
        .when(safety)
        .result(any());
    when(planner.plan("Slideshow", "a desert road", "", 5)).thenReturn(List.of("one", "two"));
    jobs = checking();
    final String id =
        jobs.submit(
            new ShowJobs.Request("", "", upload("a.mp3", 1), "a desert road", List.of()), true);
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(art, safety, media);
    order.verify(art).paint(ArtClient.Kind.SLIDE, "one");
    order.verify(safety).result("one".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    order.verify(media).writeJpeg(any(), any(), anyInt());
    order.verify(art).paint(ArtClient.Kind.SLIDE, "two");
    order.verify(safety).result("two".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    order.verify(media).writeJpeg(any(), any(), anyInt());
    assertThat(inPlace).containsExactly(List.of(), List.of("slide-0.jpg"));
    assertThat(store.find(id)).contains(new Show(id, "Slideshow", "", 100.0, 2, true, NOW));
    verify(safety, never()).photo(any());
  }

  @Test
  void aRefusedPaintedPictureEndsTheSlideshowWithItsSentenceAndKeepsNothing() throws Exception {
    doThrow(new Safety.Refused(Safety.RESULT_UNCHECKED))
        .when(safety)
        .result("two".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    when(planner.plan("Slideshow", "a desert road", "", 5))
        .thenReturn(List.of("one", "two", "three"));
    jobs = checking();
    final String id =
        jobs.submit(
            new ShowJobs.Request("", "", upload("a.mp3", 1), "a desert road", List.of()), true);
    assertThat(jobs.get(id))
        .contains(
            new ShowJobs.Job(
                id, ShowJobs.Stage.ERROR, "Slideshow", 0, 0, Safety.RESULT_UNCHECKED, NOW));
    assertThat(store.find(id)).isEmpty();
    assertThat(dir.resolve("shows").resolve(id)).doesNotExist();
    verify(art, never()).paint(ArtClient.Kind.SLIDE, "three");
    // The line moves on: the next slideshow has nothing ahead of it.
    assertThat(jobs.ahead("next")).isEqualTo(new ShowJobs.Ahead(0, 0));
  }

  @Test
  void anUncheckedSlideshowIsNotLookedAtEvenWhereSafetyIs() throws Exception {
    when(planner.plan(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of("one"));
    jobs = checking();
    jobs.submit(
        new ShowJobs.Request("T", "", upload("a.mp3", 1), "", List.of(upload("a.jpg", 10))), false);
    final String painted =
        jobs.submit(new ShowJobs.Request("", "", upload("b.mp3", 1), "a road", List.of()));
    org.mockito.Mockito.verifyNoInteractions(safety);
    verify(media, never())
        .writeJpeg(
            any(), eq(dir.resolve("shows").resolve(painted).resolve(ShowJobs.UNSEEN)), anyInt());
    assertThat(store.list()).hasSize(2);
    // Asked to check where there is no safety, a slideshow is made as an unchecked one.
    final ShowJobs bare = jobs(new DirectExecutorService());
    final String id =
        bare.submit(
            new ShowJobs.Request("T", "", upload("c.mp3", 1), "", List.of(upload("c.jpg", 12))),
            true);
    verify(media)
        .writeJpeg(any(), eq(dir.resolve("shows").resolve(id).resolve("slide-0.jpg")), eq(1920));
    assertThat(store.find(id)).isPresent();
  }

  @Test
  void whereARecordingCameFromAndWhatWasAskedOfThePicturesAreKept() throws Exception {
    final String words = "we grew up in Ohio on a squeaky bunk";
    when(transcriber.words(any())).thenReturn(words);
    when(planner.plan("Ours", words, "paper cut-outs", 5)).thenReturn(List.of("one"));
    final String id =
        jobs.submit(
            new ShowJobs.Request(
                "Ours",
                "",
                upload("a.mp3", 1),
                "paper cut-outs",
                List.of(),
                "https://example.com/ours.mp3"));
    assertThat(store.answers(id))
        .contains(
            new ShowAnswers(
                "Ours",
                "",
                "https://example.com/ours.mp3",
                "paper cut-outs",
                0,
                words,
                List.of("one")));
    // A song's description is kept too, and nothing is heard.
    song();
    when(planner.plan("Dana's Day", "[Verse 1]\nOh Dana", "blond hair", 5))
        .thenReturn(List.of("two"));
    final String sung = jobs.submit(new ShowJobs.Request("", SONG, null, "blond hair", List.of()));
    assertThat(store.answers(sung))
        .contains(new ShowAnswers("", SONG, "", "blond hair", 0, "", List.of("two")));
  }

  @Test
  void aSlideshowThatFailsKeepsNoAnswers() throws Exception {
    when(art.paint(any(), anyString())).thenThrow(new IOException("art down"));
    when(planner.plan(anyString(), anyString(), anyString(), anyInt())).thenReturn(List.of("one"));
    final String id =
        jobs.submit(new ShowJobs.Request("T", "", upload("a.mp3", 1), "x", List.of()));
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(ShowJobs.Stage.ERROR);
    assertThat(store.answers(id)).isEmpty();
  }

  @Test
  void anInstrumentalsPicturesArePlannedFromWhatWasAskedOfTheMusic() {
    final Song sung = new Song(SONG, "Dana's Day", "[Verse 1]\nOh Dana", "pop", Songs.dana(), NOW);
    assertThat(ShowJobs.words(sung)).isEqualTo("[Verse 1]\nOh Dana");
    final Song tune =
        new Song(
            SONG,
            "Morning",
            "",
            "s",
            SongRequest.instrumental(
                "Morning", "Calm and Peaceful", "A red kayak", "ballad", "", ""),
            NOW);
    assertThat(ShowJobs.words(tune))
        .startsWith("An instrumental piece without words, so there is no story to follow:")
        .endsWith(
            "changing gently from first to last."
                + "\nThe feeling it conveys: calm and peaceful"
                + "\nThe music: piano ballad"
                + "\nIts cover shows: A red kayak");
    // A style typed in is named as typed, and no cover asked for is none to speak of.
    final Song typed =
        new Song(
            SONG,
            "Morning",
            "",
            "s",
            SongRequest.instrumental("Morning", "Joyful", "", "Sea Shanty", "", ""),
            NOW);
    assertThat(ShowJobs.words(typed))
        .endsWith("\nThe feeling it conveys: joyful\nThe music: sea shanty");
  }
}
