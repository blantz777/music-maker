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

import jakarta.annotation.PreDestroy;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Makes songs in the background: the lyrics are written, then the music model sings them, then the
 * song is kept and its cover is started ({@link CoverJobs}). The page polls a job by its id, which
 * is also the finished song's id.
 */
@Service
public class SongJobs {

  /** How long a finished job stays in memory; the song itself stays on disk. */
  static final Duration RETENTION = Duration.ofHours(1);

  /** Shown when the lyrics can't be written. */
  static final String NO_LYRICS =
      "The lyrics couldn't be written just now. Please try again in a few minutes.";

  /** Shown when the music model can't be reached or fails. */
  static final String NO_MUSIC =
      "The music model isn't answering just now. Please try again in a few minutes.";

  /** Shown when a step runs out of time. */
  static final String TOO_SLOW = "This took too long. Please try again in a few minutes.";

  /** Where a job is. */
  public enum Stage {
    /** The lyrics are being written. */
    LYRICS,
    /** The music model is singing them. */
    MUSIC,
    /** The song is kept and can be played. */
    DONE,
    /** It failed; {@link Job#error()} says why. */
    ERROR
  }

  /**
   * A job, as the page sees it.
   *
   * @param id the job's id, and the song's once it is done
   * @param stage where it is
   * @param title the song's title, once the lyrics are written
   * @param lyrics the lyrics, once written
   * @param error a plain sentence, once {@link Stage#ERROR}; what went wrong technically is in the
   *     log only, since it names hosts and files that are nobody else's business
   * @param finishedAt when it finished or failed
   */
  public record Job(
      String id,
      Stage stage,
      @Nullable String title,
      @Nullable String lyrics,
      @Nullable String error,
      @Nullable Instant finishedAt) {}

  private static final Logger log = LoggerFactory.getLogger(SongJobs.class);

  private final Map<String, Job> jobs = new ConcurrentHashMap<>();
  private final LyricsWriter writer;
  private final MusicClient music;
  private final SongStore store;
  private final CoverJobs covers;
  private final @Nullable Safety safety;
  private final ExecutorService executor;
  private final Clock clock;

  /**
   * Creates the service with a virtual-thread executor and the system clock.
   *
   * @param writer writes the lyrics
   * @param music plays the song
   * @param store keeps it
   * @param covers paints its cover afterwards
   * @param safety reads the lyrics written for a visitor from outside
   */
  @Autowired
  public SongJobs(
      final LyricsWriter writer,
      final MusicClient music,
      final SongStore store,
      final CoverJobs covers,
      final Safety safety) {
    this(
        writer,
        music,
        store,
        covers,
        safety,
        Executors.newVirtualThreadPerTaskExecutor(),
        Clock.systemUTC());
  }

  SongJobs(
      final LyricsWriter writer,
      final MusicClient music,
      final SongStore store,
      final CoverJobs covers,
      final ExecutorService executor,
      final Clock clock) {
    this(writer, music, store, covers, null, executor, clock);
  }

  SongJobs(
      final LyricsWriter writer,
      final MusicClient music,
      final SongStore store,
      final CoverJobs covers,
      final @Nullable Safety safety,
      final ExecutorService executor,
      final Clock clock) {
    this.safety = safety;
    this.writer = writer;
    this.music = music;
    this.store = store;
    this.covers = covers;
    this.executor = executor;
    this.clock = clock;
  }

  /**
   * Starts a song.
   *
   * @param request the wizard's answers
   * @return the id to poll with {@link #get(String)}
   */
  public String submit(final SongRequest request) {
    return submit(request, false);
  }

  /**
   * Starts a song, as {@link #submit(SongRequest)} does. A checked one is a visitor's from outside:
   * the lyrics written from their answers are read before they are shown or sung, and the cover is
   * looked at before it is kept ({@link Safety}).
   *
   * @param request the wizard's answers
   * @param checked whether the lyrics and the cover are checked
   * @return the id to poll with {@link #get(String)}
   */
  public String submit(final SongRequest request, final boolean checked) {
    return submit(request, checked, null);
  }

  /**
   * Starts a song whose lyrics are given: another take of a kept song, sung again as they are or as
   * its maker changed them. Nothing is written; a checked one's lyrics are read all the same, since
   * a visitor may have typed them.
   *
   * @param request the answers the song is kept with, which also say how it should sound
   * @param checked whether the lyrics and the cover are checked
   * @param given the title and lyrics to sing; {@code null} has them written from the answers
   * @return the id to poll with {@link #get(String)}
   */
  public String submit(
      final SongRequest request, final boolean checked, final @Nullable Lyrics given) {
    final Safety look = checked ? safety : null;
    final Instant cutoff = clock.instant().minus(RETENTION);
    jobs.values().removeIf(j -> j.finishedAt() != null && j.finishedAt().isBefore(cutoff));
    final String id = UUID.randomUUID().toString();
    // An instrumental has no lyrics to wait for: it is played at once.
    jobs.put(
        id,
        request.instrumental()
            ? new Job(id, Stage.MUSIC, request.title(), "", null, null)
            : new Job(id, Stage.LYRICS, null, null, null, null));
    executor.execute(() -> make(id, request, look, given));
    return id;
  }

  /**
   * The songs in the making: started, and neither kept nor failed yet.
   *
   * @return their ids
   */
  public List<String> unfinished() {
    return jobs.values().stream().filter(j -> j.finishedAt() == null).map(Job::id).toList();
  }

  /**
   * Forgets a finished job, when its song is deleted.
   *
   * @param id the job's id
   */
  public void forget(final String id) {
    jobs.remove(id);
  }

  /**
   * A job, or a song kept by an earlier run.
   *
   * @param id the id {@link #submit(SongRequest)} returned
   * @return where it is, or empty if unknown
   */
  public Optional<Job> get(final String id) {
    final Job job = jobs.get(id);
    if (job != null) return Optional.of(job);
    return store
        .find(id)
        .map(s -> new Job(s.id(), Stage.DONE, s.title(), s.lyrics(), null, s.created()));
  }

  private void make(
      final String id,
      final SongRequest request,
      final @Nullable Safety look,
      final @Nullable Lyrics given) {
    final boolean wordless = request.instrumental();
    Lyrics lyrics = new Lyrics(wordless ? request.title() : "", "");
    Stage stage = Stage.LYRICS;
    try {
      if (wordless) {
        // Nothing is written or read: its title and feeling were read when they were typed.
        if (given != null) lyrics = new Lyrics(given.title(), "");
      } else {
        final Lyrics written = given != null ? given : words(request);
        // Refused lyrics are shown to nobody, their maker included.
        if (look != null) look.lyrics(written.title(), written.text());
        lyrics = written;
      }
      stage = Stage.MUSIC;
      jobs.put(id, new Job(id, stage, lyrics.title(), lyrics.text(), null, null));
      final String style = SongSound.style(request);
      final int bpm = Catalog.tempo(request.tempo()).bpm();
      final byte[] mp3 =
          music.compose(
              style,
              wordless ? SongSound.INSTRUMENTAL : SongSound.sung(lyrics.text(), request),
              wordless
                  ? Catalog.length(request.length()).seconds()
                  : SongSound.seconds(lyrics.text(), bpm),
              bpm);
      final Instant now = clock.instant();
      final Song song = new Song(id, lyrics.title(), lyrics.text(), style, request, now);
      store.save(song, mp3);
      jobs.put(id, new Job(id, Stage.DONE, lyrics.title(), lyrics.text(), null, now));
      if (look != null) covers.start(song, true);
      else covers.start(song);
      log.info("SongJobs: {} done, {} bytes", id, mp3.length);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      fail(id, stage, lyrics, e);
    } catch (Exception e) {
      fail(id, stage, lyrics, e);
    }
  }

  /** A brought song's lyrics are its maker's own; any other song's are written from its answers. */
  private Lyrics words(final SongRequest request) {
    return request.own() ? new Lyrics(request.title(), request.words()) : writer.write(request);
  }

  private void fail(final String id, final Stage stage, final Lyrics lyrics, final Exception e) {
    final String detail = e.getMessage() != null ? e.getMessage() : e.toString();
    log.warn("SongJobs: {} failed at {}: {}", id, stage, detail);
    jobs.put(
        id,
        new Job(
            id,
            Stage.ERROR,
            lyrics.title(),
            lyrics.text(),
            explain(stage, e, detail),
            clock.instant()));
  }

  /** A plain sentence for a failure at {@code stage}. */
  static String explain(final Stage stage, final Exception e, final String detail) {
    // A refusal's message is the sentence for the maker.
    if (e instanceof Safety.Refused) return detail;
    if (e instanceof HttpTimeoutException
        || detail.toLowerCase(Locale.ROOT).contains("timed out")) {
      return TOO_SLOW;
    }
    return stage == Stage.LYRICS ? NO_LYRICS : NO_MUSIC;
  }

  /** Stops accepting work and interrupts running jobs on shutdown. */
  @PreDestroy
  public void shutdown() {
    executor.shutdownNow();
  }
}
