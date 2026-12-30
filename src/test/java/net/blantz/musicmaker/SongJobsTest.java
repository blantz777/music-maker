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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import net.blantz.appcommons.testing.DirectExecutorService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SongJobsTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  private final LyricsWriter writer = mock(LyricsWriter.class);
  private final MusicClient music = mock(MusicClient.class);
  private final SongStore store = mock(SongStore.class);
  private final CoverJobs covers = mock(CoverJobs.class);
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
  private final SongJobs jobs =
      new SongJobs(writer, music, store, covers, new DirectExecutorService(), clock);

  @Test
  void aSongIsWrittenSungAndKept() throws Exception {
    final SongRequest request =
        new SongRequest(
            "Dana",
            "Brian",
            "DAY-nuh",
            "",
            "Birthday",
            "sister",
            "country",
            "male",
            "funny",
            "upbeat",
            "medium",
            "",
            "",
            "",
            "",
            "",
            "");
    when(writer.write(request)).thenReturn(new Lyrics("Dana's Day", "[Verse 1]\nOh Dana"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1, 2});

    final String id = jobs.submit(request);

    verify(music)
        .compose(SongSound.style(request), "[Verse 1]\nOh DAY-nuh", SongSound.MIN_SECONDS, 126);
    final ArgumentCaptor<Song> kept = ArgumentCaptor.forClass(Song.class);
    verify(store).save(kept.capture(), any());
    assertThat(kept.getValue())
        .isEqualTo(
            new Song(
                id, "Dana's Day", "[Verse 1]\nOh Dana", SongSound.style(request), request, NOW));
    assertThat(jobs.get(id))
        .contains(
            new SongJobs.Job(
                id, SongJobs.Stage.DONE, "Dana's Day", "[Verse 1]\nOh Dana", null, NOW));
    // The cover is started once the song is kept.
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(store, covers);
    order.verify(store).save(any(), any());
    order.verify(covers).start(kept.getValue());
  }

  @Test
  void aLyricsFailureIsExplained() {
    when(writer.write(any())).thenThrow(new IllegalStateException("lyrics: the model wrote none"));
    final String id = jobs.submit(Songs.dana());
    assertThat(jobs.get(id))
        .contains(new SongJobs.Job(id, SongJobs.Stage.ERROR, "", "", SongJobs.NO_LYRICS, NOW));
  }

  @Test
  void aMusicFailureKeepsTheLyricsAndIsExplained() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt()))
        .thenThrow(new IOException("music server error: the song failed"));
    final String id = jobs.submit(Songs.dana());
    final SongJobs.Job job = jobs.get(id).orElseThrow();
    assertThat(job.stage()).isEqualTo(SongJobs.Stage.ERROR);
    assertThat(job.title()).isEqualTo("T");
    assertThat(job.lyrics()).isEqualTo("[Verse 1]\nHi");
    assertThat(job.error()).isEqualTo(SongJobs.NO_MUSIC);
    org.mockito.Mockito.verifyNoInteractions(covers);
  }

  @Test
  void anInterruptedSongFailsAndKeepsTheInterrupt() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt()))
        .thenThrow(new InterruptedException());
    final String id = jobs.submit(Songs.dana());
    assertThat(Thread.interrupted()).isTrue();
    final SongJobs.Job job = jobs.get(id).orElseThrow();
    assertThat(job.error()).isEqualTo(SongJobs.NO_MUSIC);
  }

  @Test
  void timeoutsAreExplainedAsTooSlow() {
    assertThat(SongJobs.explain(SongJobs.Stage.LYRICS, new HttpTimeoutException("x"), "x"))
        .isEqualTo(SongJobs.TOO_SLOW);
    assertThat(
            SongJobs.explain(SongJobs.Stage.MUSIC, new IOException("y"), "Music server Timed Out"))
        .isEqualTo(SongJobs.TOO_SLOW);
  }

  @Test
  void aSongStillBeingMadeIsKeptWhenAnotherIsAsked() {
    final java.util.concurrent.ExecutorService later =
        org.mockito.Mockito.mock(java.util.concurrent.ExecutorService.class);
    final SongJobs slow = new SongJobs(writer, music, store, covers, later, clock);
    final String first = slow.submit(Songs.dana());
    now.set(NOW.plus(SongJobs.RETENTION).plusSeconds(1));
    slow.submit(Songs.dana());
    assertThat(slow.get(first).orElseThrow().stage()).isEqualTo(SongJobs.Stage.LYRICS);
  }

  @Test
  void finishedJobsAreForgottenAfterAnHourButKeptSongsAreStillFound() {
    when(writer.write(any())).thenThrow(new IllegalStateException("no"));
    final String old = jobs.submit(Songs.dana());
    now.set(NOW.plus(SongJobs.RETENTION).minusSeconds(1));
    final String recent = jobs.submit(Songs.dana());
    assertThat(jobs.get(old)).isPresent();

    now.set(NOW.plus(SongJobs.RETENTION).plusSeconds(1));
    jobs.submit(Songs.dana());
    when(store.find(old)).thenReturn(Optional.empty());
    assertThat(jobs.get(old)).isEmpty();
    assertThat(jobs.get(recent)).isPresent();

    final Song kept = new Song("kept", "T", "L", "s", Songs.dana(), NOW);
    when(store.find("kept")).thenReturn(Optional.of(kept));
    assertThat(jobs.get("kept"))
        .contains(new SongJobs.Job("kept", SongJobs.Stage.DONE, "T", "L", null, NOW));
  }

  @Test
  void theSpringConstructorAndShutdownWork() {
    final SongJobs real = new SongJobs(writer, music, store, covers, mock(Safety.class));
    real.shutdown();
    assertThat(real.get("nope")).isEmpty();
  }

  @Test
  void aDeletedSongsJobIsForgotten() {
    when(writer.write(any())).thenThrow(new IllegalStateException("no"));
    final String id = jobs.submit(Songs.dana());
    assertThat(jobs.get(id)).isPresent();
    jobs.forget(id);
    when(store.find(id)).thenReturn(Optional.empty());
    assertThat(jobs.get(id)).isEmpty();
  }

  @Test
  void aSongIsInTheMakingUntilItIsKeptOrFails() throws Exception {
    final java.util.List<Runnable> held = new java.util.ArrayList<>();
    final SongJobs slow =
        new SongJobs(
            writer,
            music,
            store,
            covers,
            new DirectExecutorService() {
              @Override
              public void execute(final Runnable task) {
                held.add(task);
              }
            },
            clock);
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt()))
        .thenReturn(new byte[] {1})
        .thenThrow(new IOException("down"));
    final String first = slow.submit(Songs.dana());
    final String second = slow.submit(Songs.dana());
    assertThat(slow.unfinished()).containsExactlyInAnyOrder(first, second);
    held.get(0).run();
    assertThat(slow.unfinished()).containsExactly(second);
    held.get(1).run();
    assertThat(slow.unfinished()).isEmpty();
  }

  @Test
  void aFailedSongSaysNothingOfWhatWentWrongInside() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt()))
        .thenThrow(new IOException("http://10.0.1.246:8096 refused /Users/brian/x"));
    final String id = jobs.submit(Songs.dana());
    assertThat(jobs.get(id).orElseThrow())
        .isEqualTo(
            new SongJobs.Job(
                id, SongJobs.Stage.ERROR, "T", "[Verse 1]\nHi", SongJobs.NO_MUSIC, NOW));
    assertThat(jobs.get(id).orElseThrow().toString()).doesNotContain("10.0.1.246", "/Users");
  }

  // -- Checked songs: a visitor's from outside (cluster-build#51) ---------------------------------

  private final Safety safety = mock(Safety.class);

  private SongJobs checking() {
    return new SongJobs(writer, music, store, covers, safety, new DirectExecutorService(), clock);
  }

  @Test
  void aCheckedSongsLyricsAreReadBeforeTheyAreSungAndItsCoverIsChecked() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final String id = checking().submit(Songs.dana(), true);
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(writer, safety, music, store);
    order.verify(writer).write(Songs.dana());
    order.verify(safety).lyrics("T", "[Verse 1]\nHi");
    order.verify(music).compose(anyString(), anyString(), anyInt(), anyInt());
    order.verify(store).save(any(), any());
    final Song song =
        new Song(id, "T", "[Verse 1]\nHi", SongSound.style(Songs.dana()), Songs.dana(), NOW);
    verify(covers).start(song, true);
    verify(covers, org.mockito.Mockito.never()).start(any());
  }

  @Test
  void refusedLyricsAreNeitherShownNorSungNorKept() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    org.mockito.Mockito.doThrow(new Safety.Refused(Safety.LYRICS_REFUSED))
        .when(safety)
        .lyrics(any(), any());
    final SongJobs jobs = checking();
    final String id = jobs.submit(Songs.dana(), true);
    assertThat(jobs.get(id))
        .contains(new SongJobs.Job(id, SongJobs.Stage.ERROR, "", "", Safety.LYRICS_REFUSED, NOW));
    org.mockito.Mockito.verifyNoInteractions(music, covers);
    verify(store, org.mockito.Mockito.never()).save(any(), any());
  }

  @Test
  void anUncheckedSongIsNotReadEvenWhereSafetyIs() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final SongJobs jobs = checking();
    jobs.submit(Songs.dana(), false);
    jobs.submit(Songs.dana());
    org.mockito.Mockito.verifyNoInteractions(safety);
    verify(covers, org.mockito.Mockito.times(2)).start(any());
    verify(covers, org.mockito.Mockito.never())
        .start(any(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void askedToCheckWhereThereIsNoSafetyASongIsMadeAsAnUncheckedOne() throws Exception {
    when(writer.write(any())).thenReturn(new Lyrics("T", "[Verse 1]\nHi"));
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final String id = jobs.submit(Songs.dana(), true);
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(SongJobs.Stage.DONE);
    verify(covers).start(any());
  }

  @Test
  void aRefusalIsExplainedInItsOwnWords() {
    assertThat(
            SongJobs.explain(
                SongJobs.Stage.LYRICS, new Safety.Refused("It timed out."), "It timed out."))
        .isEqualTo("It timed out.");
    assertThat(
            SongJobs.explain(
                SongJobs.Stage.MUSIC,
                new Safety.Refused(Safety.LYRICS_UNCHECKED),
                Safety.LYRICS_UNCHECKED))
        .isEqualTo(Safety.LYRICS_UNCHECKED);
  }

  @Test
  void givenLyricsAreSungAsTheyAreAndNothingIsWritten() throws Exception {
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final Lyrics given = new Lyrics("Dana Again", "[Verse 1]\nOh Dana");
    final String id = jobs.submit(Songs.dana(), false, given);
    org.mockito.Mockito.verifyNoInteractions(writer);
    verify(music)
        .compose(SongSound.style(Songs.dana()), "[Verse 1]\nOh Dana", SongSound.MIN_SECONDS, 126);
    final Song song =
        new Song(
            id,
            "Dana Again",
            "[Verse 1]\nOh Dana",
            SongSound.style(Songs.dana()),
            Songs.dana(),
            NOW);
    verify(store).save(org.mockito.ArgumentMatchers.eq(song), any());
    verify(covers).start(song);
  }

  @Test
  void aVisitorsGivenLyricsAreReadBeforeTheyAreSung() throws Exception {
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final SongJobs jobs = checking();
    final String id = jobs.submit(Songs.dana(), true, new Lyrics("T", "[Verse 1]\nHi"));
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(safety, music);
    order.verify(safety).lyrics("T", "[Verse 1]\nHi");
    order.verify(music).compose(anyString(), anyString(), anyInt(), anyInt());
    org.mockito.Mockito.verifyNoInteractions(writer);
    assertThat(jobs.get(id).orElseThrow().stage()).isEqualTo(SongJobs.Stage.DONE);
    // Refused ones are not sung.
    org.mockito.Mockito.doThrow(new Safety.Refused(Safety.LYRICS_REFUSED))
        .when(safety)
        .lyrics(any(), any());
    final String refused = jobs.submit(Songs.dana(), true, new Lyrics("T", "[Verse 1]\nNo"));
    assertThat(jobs.get(refused).orElseThrow().error()).isEqualTo(Safety.LYRICS_REFUSED);
    verify(music, org.mockito.Mockito.times(1))
        .compose(anyString(), anyString(), anyInt(), anyInt());
  }

  @Test
  void anInstrumentalIsPlayedWithoutLyricsForAsLongAsItsLengthSays() throws Exception {
    final SongRequest tune =
        SongRequest.instrumental(
            "Morning on the Lake", "Calm and Peaceful", "", "swing", "slow", "medium");
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});

    final String id = jobs.submit(tune);

    org.mockito.Mockito.verifyNoInteractions(writer);
    verify(music).compose(SongSound.style(tune), SongSound.INSTRUMENTAL, 120, 72);
    final Song kept = new Song(id, "Morning on the Lake", "", SongSound.style(tune), tune, NOW);
    verify(store).save(org.mockito.ArgumentMatchers.eq(kept), any());
    verify(covers).start(kept);
    assertThat(jobs.get(id))
        .contains(new SongJobs.Job(id, SongJobs.Stage.DONE, "Morning on the Lake", "", null, NOW));
  }

  @Test
  void aBroughtSongIsSungToItsMakersLyricsAndNothingIsWritten() throws Exception {
    final String words = "[Verse 1]\nThe road is long\nAnd I am small";
    final SongRequest own = SongRequest.own("Home", words, "Wistful", "", "swing", "male", "slow");
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});

    final String id = jobs.submit(own);

    org.mockito.Mockito.verifyNoInteractions(writer);
    verify(music).compose(SongSound.style(own), words, SongSound.seconds(words, 72), 72);
    final Song kept = new Song(id, "Home", words, SongSound.style(own), own, NOW);
    verify(store).save(org.mockito.ArgumentMatchers.eq(kept), any());
    assertThat(jobs.get(id))
        .contains(new SongJobs.Job(id, SongJobs.Stage.DONE, "Home", words, null, NOW));
  }

  @Test
  void aVisitorsBroughtLyricsAreReadBeforeTheyAreSung() throws Exception {
    final Safety look = mock(Safety.class);
    final SongJobs checking =
        new SongJobs(writer, music, store, covers, look, new DirectExecutorService(), clock);
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    checking.submit(SongRequest.own("Home", "la la", "", "", "", "", ""), true);
    verify(look).lyrics("Home", "[Verse 1]\nla la");
    org.mockito.Mockito.verifyNoInteractions(writer);
  }

  @Test
  void anInstrumentalStartsAtTheMusicAndASongAtItsLyrics() {
    final SongJobs waiting =
        new SongJobs(
            writer, music, store, covers, mock(java.util.concurrent.ExecutorService.class), clock);
    final String tune =
        waiting.submit(
            SongRequest.instrumental(
                "Morning on the Lake", "Calm and Peaceful", "", "swing", "slow", "medium"));
    assertThat(waiting.get(tune))
        .contains(
            new SongJobs.Job(tune, SongJobs.Stage.MUSIC, "Morning on the Lake", "", null, null));
    final String sung = waiting.submit(Songs.dana());
    assertThat(waiting.get(sung))
        .contains(new SongJobs.Job(sung, SongJobs.Stage.LYRICS, null, null, null, null));
  }

  @Test
  void anotherTakeOfAnInstrumentalMayHaveANewTitleAndStillNoLyrics() throws Exception {
    final SongRequest tune =
        SongRequest.instrumental(
            "Morning on the Lake", "Calm and Peaceful", "", "swing", "slow", "medium");
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    final String id = jobs.submit(tune, false, new Lyrics("Evening", "words nobody sings"));
    verify(music).compose(SongSound.style(tune), SongSound.INSTRUMENTAL, 120, 72);
    assertThat(jobs.get(id))
        .contains(new SongJobs.Job(id, SongJobs.Stage.DONE, "Evening", "", null, NOW));
  }

  @Test
  void anInstrumentalThatCantBePlayedKeepsItsTitleAndIsExplained() throws Exception {
    when(music.compose(anyString(), anyString(), anyInt(), anyInt()))
        .thenThrow(new IOException("music error"));
    final String id =
        jobs.submit(
            SongRequest.instrumental(
                "Morning on the Lake", "Calm and Peaceful", "", "swing", "slow", "medium"));
    assertThat(jobs.get(id))
        .contains(
            new SongJobs.Job(
                id, SongJobs.Stage.ERROR, "Morning on the Lake", "", SongJobs.NO_MUSIC, NOW));
  }

  @Test
  void aVisitorsInstrumentalHasNoLyricsToReadAndItsCoverIsLookedAt() throws Exception {
    final Safety look = mock(Safety.class);
    final SongJobs checking =
        new SongJobs(writer, music, store, covers, look, new DirectExecutorService(), clock);
    when(music.compose(anyString(), anyString(), anyInt(), anyInt())).thenReturn(new byte[] {1});
    checking.submit(
        SongRequest.instrumental(
            "Morning on the Lake", "Calm and Peaceful", "", "swing", "slow", "medium"),
        true);
    org.mockito.Mockito.verifyNoInteractions(look);
    verify(covers).start(any(Song.class), org.mockito.ArgumentMatchers.eq(true));
  }
}
