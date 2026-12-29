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

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Puts slideshows together in the background: the audio is made ready (a Music Maker song, or any
 * uploaded recording), then the pictures (the user's photos, or pictures painted for it), then the
 * slideshow is kept. Painted slideshows are painted one at a time, in the order they came ({@link
 * WaitingLine}). The page polls a job by its id, which is also the finished slideshow's id. The MP4
 * is made the same way, when it is asked for.
 */
@Service
public class ShowJobs {

  /** How long a finished job stays in memory; the slideshow itself stays on disk. */
  static final Duration RETENTION = Duration.ofHours(1);

  /** One painted picture for about this many seconds of audio. */
  static final int SECONDS_A_SLIDE = 20;

  /** The fewest pictures painted. */
  static final int FEWEST = 4;

  /** A photo's longest side as kept, in pixels. */
  static final int PHOTO_SIDE = 1920;

  /** Shown when the audio can't be read. */
  static final String NO_AUDIO =
      "That audio file couldn't be read. Please try an MP3, M4A or WAV file.";

  /** A recording that is longer than a slideshow is made for. */
  static final class TooLong extends IOException {
    private static final long serialVersionUID = 1L;

    private final String sentence;

    TooLong(final long seconds) {
      this("That recording is longer than " + seconds / 60 + " minutes. Please use a shorter one.");
    }

    private TooLong(final String sentence) {
      super(sentence);
      this.sentence = sentence;
    }

    /** What to tell the maker. */
    String sentence() {
      return sentence;
    }
  }

  /** Shown when none of the photos can be read. */
  static final String NO_PHOTOS =
      "None of those photos could be read. Please try JPEG or PNG files.";

  /** Shown when the pictures can't be painted. */
  static final String NO_ART =
      "The pictures couldn't be painted just now. Please try again in a few minutes.";

  /** The fewest words heard in a recording that count as its words. */
  static final int FEWEST_WORDS = 8;

  /** How long one painted picture is taken to need until one has been timed. */
  static final Duration A_PICTURE = Duration.ofSeconds(50);

  /** A photo's slide while it is looked at: no page asks for a file of this name. */
  static final String UNSEEN = "unseen.jpg";

  /** What the pictures are planned from when a recording has no words to go by. */
  static final String NO_WORDS = "An instrumental piece without words. Go by its title.";

  /**
   * What a kept song's pictures are planned from: its lyrics, or for an instrumental, which has
   * none, what its maker asked of the music and its cover.
   */
  static String words(final Song song) {
    final SongRequest asked = song.request();
    if (!asked.instrumental()) return song.lyrics();
    final String style =
        Catalog.style(asked.style()).map(Catalog.Style::label).orElse(asked.style());
    // Lower case throughout: the planner takes a capitalized word inside a line for a name.
    return ("An instrumental piece without words, so there is no story to follow: the pictures are"
            + " places and things that carry its feeling, changing gently from first to last."
            + "\nThe feeling it conveys: "
            + asked.feeling().toLowerCase(Locale.ROOT)
            + "\nThe music: "
            + style.toLowerCase(Locale.ROOT)
            + (asked.cover().isEmpty() ? "" : "\nIts cover shows: " + asked.cover()))
        .strip();
  }

  /** Where a job is. */
  public enum Stage {
    /** The audio is being made ready. */
    AUDIO,
    /** Other painted slideshows are ahead of it; {@link #ahead(String)} says how much. */
    WAITING,
    /** The recording is being listened to, for words to paint pictures from. */
    WORDS,
    /** The pictures are being made ready or painted. */
    PICTURES,
    /** The slideshow is kept and can be played. */
    DONE,
    /** It failed; {@link Job#error()} says why. */
    ERROR
  }

  /** Where a slideshow's MP4 is. */
  public enum Video {
    /** It hasn't been asked for (or failed). */
    NONE,
    /** It is being made. */
    MAKING,
    /** It can be downloaded. */
    READY
  }

  /**
   * What a slideshow is made from.
   *
   * @param title its title; empty takes the song's, or "Slideshow"
   * @param songId the Music Maker song it plays, or empty
   * @param audio an uploaded recording, when there is no song
   * @param about what the painted pictures should bring out (of a song or uploaded audio), beside
   *     the lyrics or the recording's own words, which are followed; optional
   * @param photos the user's photos, in order; none has the pictures painted
   * @param source where an uploaded recording came from, as it is kept with the slideshow: its file
   *     name, or the link it was fetched from; empty for a song
   */
  public record Request(
      String title,
      String songId,
      @Nullable Path audio,
      String about,
      List<Path> photos,
      String source) {

    /**
     * A request that says nothing of where its recording came from.
     *
     * @param title its title
     * @param songId the Music Maker song it plays, or empty
     * @param audio an uploaded recording, when there is no song
     * @param about what the painted pictures should bring out
     * @param photos the user's photos
     */
    public Request(
        final String title,
        final String songId,
        final @Nullable Path audio,
        final String about,
        final List<Path> photos) {
      this(title, songId, audio, about, photos, "");
    }
  }

  /** The pictures of a slideshow, and what was heard and planned on the way to painted ones. */
  private record Pictures(int slides, String heard, List<String> scenes) {}

  /**
   * A job, as the page sees it.
   *
   * @param id the job's id, and the slideshow's once it is done
   * @param stage where it is
   * @param title the slideshow's title
   * @param done how many pictures are ready
   * @param total how many there will be
   * @param error a plain sentence, once {@link Stage#ERROR}
   * @param finishedAt when it finished or failed
   */
  public record Job(
      String id,
      Stage stage,
      String title,
      int done,
      int total,
      @Nullable String error,
      @Nullable Instant finishedAt) {}

  /**
   * What a waiting slideshow has ahead of it.
   *
   * @param shows how many slideshows are painted before it
   * @param seconds about how long until its own painting starts
   */
  public record Ahead(int shows, long seconds) {}

  private static final Logger log = LoggerFactory.getLogger(ShowJobs.class);

  private final Map<String, Job> jobs = new ConcurrentHashMap<>();
  private final Set<String> filming = ConcurrentHashMap.newKeySet();
  private final WaitingLine line = new WaitingLine();
  private final Semaphore encoder = new Semaphore(1);
  private final AtomicLong pictureMillis = new AtomicLong(A_PICTURE.toMillis());
  private final MusicMakerProperties props;
  private final SongStore songs;
  private final ShowStore store;
  private final Media media;
  private final ScenePlanner planner;
  private final ArtClient art;
  private final Transcriber transcriber;
  private final @Nullable Safety safety;
  private final ExecutorService executor;
  private final Clock clock;

  /**
   * Creates the service with a virtual-thread executor and the system clock.
   *
   * @param props how many pictures are painted
   * @param songs the songs a slideshow can play
   * @param store keeps slideshows
   * @param media converts audio and photos, and makes the MP4
   * @param planner decides what painted pictures show
   * @param art paints them
   * @param transcriber hears the words of an uploaded recording
   * @param safety looks at the photos and painted pictures of a visitor from outside
   */
  // One collaborator per step of the job.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  @Autowired
  public ShowJobs(
      final MusicMakerProperties props,
      final SongStore songs,
      final ShowStore store,
      final Media media,
      final ScenePlanner planner,
      final ArtClient art,
      final Transcriber transcriber,
      final Safety safety) {
    this(
        props,
        songs,
        store,
        media,
        planner,
        art,
        transcriber,
        safety,
        Executors.newVirtualThreadPerTaskExecutor(),
        Clock.systemUTC());
  }

  // One collaborator per step of the job.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  ShowJobs(
      final MusicMakerProperties props,
      final SongStore songs,
      final ShowStore store,
      final Media media,
      final ScenePlanner planner,
      final ArtClient art,
      final Transcriber transcriber,
      final ExecutorService executor,
      final Clock clock) {
    this(props, songs, store, media, planner, art, transcriber, null, executor, clock);
  }

  // One collaborator per step of the job.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  ShowJobs(
      final MusicMakerProperties props,
      final SongStore songs,
      final ShowStore store,
      final Media media,
      final ScenePlanner planner,
      final ArtClient art,
      final Transcriber transcriber,
      final @Nullable Safety safety,
      final ExecutorService executor,
      final Clock clock) {
    this.safety = safety;
    this.props = props;
    this.songs = songs;
    this.store = store;
    this.media = media;
    this.planner = planner;
    this.art = art;
    this.transcriber = transcriber;
    this.executor = executor;
    this.clock = clock;
  }

  /**
   * Starts a slideshow.
   *
   * @param request what it is made from
   * @return the id to poll with {@link #get(String)}
   */
  public String submit(final Request request) {
    return submit(request, false);
  }

  /**
   * Starts a slideshow, as {@link #submit(Request)} does. A checked one is a visitor's from
   * outside: every photo is looked at before it is kept and every painted picture before it is
   * shown ({@link Safety}). The recording itself is not checked: no model here listens for what
   * audio must not say.
   *
   * @param request what it is made from
   * @param checked whether the photos and painted pictures are checked
   * @return the id to poll with {@link #get(String)}
   */
  public String submit(final Request request, final boolean checked) {
    final Safety look = checked ? safety : null;
    final Instant cutoff = clock.instant().minus(RETENTION);
    jobs.values().removeIf(j -> j.finishedAt() != null && j.finishedAt().isBefore(cutoff));
    final String id = UUID.randomUUID().toString();
    jobs.put(id, new Job(id, Stage.AUDIO, request.title(), 0, 0, null, null));
    executor.execute(() -> make(id, request, look));
    return id;
  }

  /**
   * The slideshows in the making: started, and neither kept nor failed yet.
   *
   * @return their ids
   */
  public List<String> unfinished() {
    return jobs.values().stream().filter(j -> j.finishedAt() == null).map(Job::id).toList();
  }

  /**
   * How many MP4s are being made or wait their turn: one is made at a time.
   *
   * @return the count
   */
  public int filming() {
    return filming.size();
  }

  /**
   * Forgets a finished job, when its slideshow is deleted.
   *
   * @param id the job's id
   */
  public void forget(final String id) {
    jobs.remove(id);
  }

  /**
   * A job, or a slideshow kept by an earlier run.
   *
   * @param id the id {@link #submit(Request)} returned
   * @return where it is, or empty if unknown
   */
  public Optional<Job> get(final String id) {
    final Job job = jobs.get(id);
    if (job != null) return Optional.of(job);
    return store
        .find(id)
        .map(
            s -> new Job(s.id(), Stage.DONE, s.title(), s.slides(), s.slides(), null, s.created()));
  }

  /**
   * What a painted slideshow has ahead of it in the line: one slideshow is painted at a time.
   *
   * @param id the id {@link #submit(Request)} returned
   * @return nothing ahead once it is its turn
   */
  public Ahead ahead(final String id) {
    final WaitingLine.Ahead ahead = line.ahead(id);
    return new Ahead(ahead.shows(), pictureMillis.get() * ahead.pictures() / 1000);
  }

  /**
   * Starts making a kept slideshow's MP4, unless it is there or being made.
   *
   * @param id the slideshow's id
   * @return false if there is no such slideshow
   */
  public boolean film(final String id) {
    final Optional<Show> show = store.find(id);
    if (show.isEmpty()) return false;
    // Not there yet, and not being made: adding it says so, for two requests at once too.
    if (store.file(id, "video.mp4").isEmpty() && filming.add(id)) {
      executor.execute(() -> film(show.get()));
    }
    return true;
  }

  /**
   * Where a slideshow's MP4 is.
   *
   * @param id the slideshow's id
   * @return ready, being made, or none
   */
  public Video video(final String id) {
    if (store.file(id, "video.mp4").isPresent()) return Video.READY;
    return filming.contains(id) ? Video.MAKING : Video.NONE;
  }

  /** How many pictures are painted for audio of this length. */
  static int pictures(final double seconds, final int most) {
    return Math.clamp(Math.round(seconds / SECONDS_A_SLIDE), FEWEST, Math.max(FEWEST, most));
  }

  private void make(final String id, final Request request, final @Nullable Safety look) {
    String title = request.title();
    String error = NO_AUDIO;
    try {
      final Path folder = store.create(id);
      final Path audio = folder.resolve("audio.mp3");
      final Optional<Song> song = songs.find(request.songId());
      if (song.isPresent()) {
        Files.copy(songs.file(song.get().id(), "mp3"), audio, StandardCopyOption.REPLACE_EXISTING);
        if (title.isEmpty()) title = song.get().title();
      } else if (request.audio() != null) {
        // A second past the longest a slideshow is made for, so that a longer one shows as such.
        media.writeMp3(request.audio(), audio, props.maxRecordingSeconds() + 1);
      } else {
        throw new IOException("no audio was given");
      }
      if (title.isEmpty()) title = "Slideshow";
      final double seconds = media.seconds(audio);
      if (song.isEmpty() && seconds > props.maxRecordingSeconds()) {
        throw new TooLong(props.maxRecordingSeconds());
      }
      final boolean painted = request.photos().isEmpty();
      error = painted ? NO_ART : NO_PHOTOS;
      final Pictures pictures =
          painted
              ? paint(id, title, folder, song, request.about(), seconds, look)
              : new Pictures(photos(id, title, folder, request.photos(), look), "", List.of());
      final int slides = pictures.slides();
      // What it was made from stays with it: asked for again, it needn't be typed again.
      store.keep(
          id,
          new ShowAnswers(
              request.title(),
              song.map(Song::id).orElse(""),
              request.source(),
              request.about(),
              request.photos().size(),
              pictures.heard(),
              pictures.scenes()));
      final Instant now = clock.instant();
      store.save(new Show(id, title, song.map(Song::id).orElse(""), seconds, slides, painted, now));
      jobs.put(id, new Job(id, Stage.DONE, title, slides, slides, null, now));
      // Not its title: what a visitor typed stays out of the log.
      log.info("ShowJobs: {} done, {} pictures, {} s", id, slides, (int) seconds);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      fail(id, title, error, e);
    } catch (Safety.Refused e) {
      // A photo or a painted picture can't be shown: nothing is kept, and the maker is told why.
      fail(id, title, e.sentence(), e);
    } catch (TooLong e) {
      fail(id, title, e.sentence(), e);
    } catch (Exception e) {
      fail(id, title, error, e);
    } finally {
      line.leave(id);
      discard(request.audio());
      request.photos().forEach(ShowJobs::discard);
    }
  }

  /**
   * The user's photos as slides; ones that can't be read are left out. A checked photo is looked at
   * as the slide it became, under a name nothing serves, and only then takes its place.
   */
  private int photos(
      final String id,
      final String title,
      final Path folder,
      final List<Path> in,
      final @Nullable Safety look)
      throws IOException, InterruptedException {
    int kept = 0;
    for (final Path photo : in) {
      jobs.put(id, new Job(id, Stage.PICTURES, title, kept, in.size(), null, null));
      final Path slide = folder.resolve("slide-" + kept + ".jpg");
      final Path made = look == null ? slide : folder.resolve(UNSEEN);
      try {
        media.writeJpeg(photo, made, PHOTO_SIDE);
      } catch (IOException e) {
        log.warn("ShowJobs: {} skips a photo -- {}", id, e.getMessage());
        continue;
      }
      if (look != null) {
        look.photo(Files.readAllBytes(made));
        Files.move(made, slide, StandardCopyOption.REPLACE_EXISTING);
      }
      kept++;
    }
    if (kept == 0) throw new IOException("no photo could be read");
    return kept;
  }

  /** Painted slides: the song's cover first when it has one, then one picture per scene. */
  private Pictures paint(
      final String id,
      final String title,
      final Path folder,
      final Optional<Song> song,
      final String about,
      final double seconds,
      final @Nullable Safety look)
      throws IOException, InterruptedException {
    // One slideshow is planned and painted at a time: the art server paints one picture at a time,
    // and planning between another's pictures would swap the art model out for the chat model.
    jobs.put(id, new Job(id, Stage.WAITING, title, 0, 0, null, null));
    line.enter(id, pictures(seconds, props.maxSlides()));
    // Stopped while it waited: the one ahead leaving can let it through before its own interrupt
    // arrives, and it would ask the model for a plan nobody will paint.
    if (executor.isShutdown()) throw new InterruptedException("stopped while waiting");
    // A song is planned from its lyrics (an instrumental from the feeling, style and cover its
    // maker asked for) and a recording from its own words, with what the user asked for as wishes;
    // a recording without words is planned from what the user asked for
    // alone, or from its title.
    String text = song.map(ShowJobs::words).orElse("");
    String wishes = song.isPresent() ? about : "";
    String heard = "";
    if (song.isEmpty()) {
      jobs.put(id, new Job(id, Stage.WORDS, title, 0, 0, null, null));
      heard = heard(id, folder.resolve("audio.mp3"));
      text = heard;
      if (text.isEmpty()) {
        text = about.isEmpty() ? NO_WORDS : about;
      } else {
        wishes = about;
      }
    }
    final List<String> scenes =
        planner.plan(title, text, wishes, pictures(seconds, props.maxSlides()));
    // Kept beside the pictures: what each was painted from, for when one comes out wrong.
    Files.write(
        folder.resolve("scenes.txt"),
        ("Asked: " + wishes + "\n" + String.join("\n", scenes)).getBytes(UTF_8));
    int made = 0;
    final Optional<Path> cover = song.flatMap(s -> songs.cover(s.id()));
    if (cover.isPresent()) {
      Files.copy(cover.get(), folder.resolve("slide-0.jpg"), StandardCopyOption.REPLACE_EXISTING);
      made = 1;
    }
    final int total = made + scenes.size();
    final Path png = folder.resolve("painting.png");
    for (final String scene : scenes) {
      jobs.put(id, new Job(id, Stage.PICTURES, title, made, total, null, null));
      final Instant began = clock.instant();
      final byte[] painted = art.paint(ArtClient.Kind.SLIDE, scene);
      if (look != null) look.result(painted);
      Files.write(png, painted);
      pictureMillis.set(Duration.between(began, clock.instant()).toMillis());
      line.painted(id);
      media.writeJpeg(png, folder.resolve("slide-" + made + ".jpg"), PHOTO_SIDE);
      made++;
    }
    Files.deleteIfExists(png);
    return new Pictures(made, heard, scenes);
  }

  /** The recording's words; empty when it has too few or can't be heard. */
  private String heard(final String id, final Path audio) throws InterruptedException {
    try {
      final String words = transcriber.words(audio);
      final int count = words.isBlank() ? 0 : words.split("\\s+").length;
      if (count >= FEWEST_WORDS) return words;
      // How many, not which: what a recording says stays out of the log.
      log.info("ShowJobs: {} has no words to go by ({} heard)", id, count);
    } catch (IOException e) {
      log.warn("ShowJobs: {} couldn't be listened to -- {}", id, e.toString());
    }
    return "";
  }

  private void fail(final String id, final String title, final String error, final Exception e) {
    log.warn("ShowJobs: {} failed: {}", id, e.toString());
    store.remove(id);
    jobs.put(id, new Job(id, Stage.ERROR, title, 0, 0, error, clock.instant()));
  }

  private void film(final Show show) {
    final String id = show.id();
    final Path folder = store.folder(id);
    final Path working = folder.resolve("video.part");
    try {
      final List<Path> slides = new java.util.ArrayList<>();
      for (int i = 0; i < show.slides(); i++) slides.add(folder.resolve("slide-" + i + ".jpg"));
      // One at a time: an encode keeps every core busy for minutes.
      encoder.acquire();
      try {
        media.video(
            slides,
            Timeline.of(show.seconds(), show.slides(), show.painted()),
            folder.resolve("audio.mp3"),
            working);
      } finally {
        encoder.release();
      }
      Files.move(working, folder.resolve("video.mp4"), StandardCopyOption.REPLACE_EXISTING);
      log.info("ShowJobs: {} has its video", id);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("ShowJobs: {} video interrupted", id);
    } catch (Exception e) {
      log.warn("ShowJobs: no video for {} -- {}", id, e.getMessage());
    } finally {
      filming.remove(id);
      discard(working);
    }
  }

  private static void discard(final @Nullable Path file) {
    if (file == null) return;
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      log.warn("ShowJobs: can't remove {} -- {}", file, e.toString());
    }
  }

  /** Stops accepting work and interrupts running jobs on shutdown. */
  @PreDestroy
  public void shutdown() {
    executor.shutdownNow();
  }
}
