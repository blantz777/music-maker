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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Paints a song's cover after the song is made, so the song never waits for it: the picture model
 * takes four to five minutes. The cover is kept beside the song as a JPEG and set into the MP3 as
 * its artwork.
 */
@Service
public class CoverJobs {

  /** Where a song's cover is. */
  public enum State {
    /** There is none, and none is being painted. */
    NONE,
    /** It is being painted. */
    PAINTING,
    /** It is kept and can be shown. */
    READY
  }

  /** The cover's longest side, in pixels. */
  static final int SIDE = 1024;

  /** What the cover shows when the wizard's cover page was left empty. */
  static final String PLAIN = "A warm, inviting painted scene that suits the song, with no people";

  /** What an instrumental's cover shows when the wizard's cover page was left empty. */
  static final String WORDLESS = "A painted landscape that suits a piece of music, with no people";

  private static final Logger log = LoggerFactory.getLogger(CoverJobs.class);

  private final Set<String> painting = ConcurrentHashMap.newKeySet();
  private final ArtClient art;
  private final Media media;
  private final SongStore store;
  private final @Nullable Safety safety;
  private final ExecutorService executor;

  /**
   * Creates the service with a virtual-thread executor.
   *
   * @param art paints the cover
   * @param media sets it into the MP3
   * @param store keeps it
   * @param safety looks at the cover painted for a visitor from outside
   */
  @Autowired
  public CoverJobs(
      final ArtClient art, final Media media, final SongStore store, final Safety safety) {
    this(art, media, store, safety, Executors.newVirtualThreadPerTaskExecutor());
  }

  CoverJobs(
      final ArtClient art,
      final Media media,
      final SongStore store,
      final ExecutorService executor) {
    this(art, media, store, null, executor);
  }

  CoverJobs(
      final ArtClient art,
      final Media media,
      final SongStore store,
      final @Nullable Safety safety,
      final ExecutorService executor) {
    this.safety = safety;
    this.art = art;
    this.media = media;
    this.store = store;
    this.executor = executor;
  }

  /**
   * Starts painting a kept song's cover.
   *
   * @param song the song
   */
  public void start(final Song song) {
    start(song, false);
  }

  /**
   * Starts painting a kept song's cover, as {@link #start(Song)} does. A checked one is for a
   * visitor from outside: the painted picture is looked at before it is kept ({@link Safety}), and
   * one that can't be shown leaves the song without a cover.
   *
   * @param song the song
   * @param checked whether the picture is checked
   */
  public void start(final Song song, final boolean checked) {
    final Safety look = checked ? safety : null;
    if (painting.add(song.id())) executor.execute(() -> paint(song, look));
  }

  /**
   * Where a song's cover is.
   *
   * @param id the song's id
   * @return ready, being painted, or none
   */
  public State state(final String id) {
    if (store.cover(id).isPresent()) return State.READY;
    return painting.contains(id) ? State.PAINTING : State.NONE;
  }

  /** What the picture model is asked for: the scene, and the title lettered on it. */
  static String prompt(final Song song) {
    final SongRequest asked = song.request();
    String shows = asked.cover().isEmpty() ? PLAIN : asked.cover();
    // An instrumental's cover has no lyrics behind it: the feeling asked for sets its mood.
    if (asked.instrumental()) {
      shows =
          (asked.cover().isEmpty() ? WORDLESS : asked.cover())
              + ". The mood is "
              + asked.feeling().toLowerCase(Locale.ROOT);
    }
    return "Album cover art, square. "
        + shows
        + ". The title \""
        + song.title().replace("\"", "")
        + "\" in elegant hand lettering across the top. No other words or letters.";
  }

  private void paint(final Song song, final @Nullable Safety look) {
    final String id = song.id();
    final Path png = store.file(id, "cover.png");
    final Path jpeg = store.file(id, "cover.jpg");
    final Path mp3 = store.file(id, "cover.mp3");
    try {
      final byte[] painted = art.paint(ArtClient.Kind.COVER, prompt(song));
      if (look != null) look.result(painted);
      Files.write(png, painted);
      media.writeJpeg(png, jpeg, SIDE);
      media.withCover(store.file(id, "mp3"), jpeg, song.title(), mp3);
      if (store.find(id).isEmpty()) {
        // Ten newer songs were made meanwhile and this one was dropped.
        log.info("CoverJobs: {} is gone, its cover is dropped", id);
        return;
      }
      // The MP3 first: once the JPEG is in place the cover counts as ready.
      Files.move(mp3, store.file(id, "mp3"), StandardCopyOption.REPLACE_EXISTING);
      Files.move(jpeg, store.file(id, "jpg"), StandardCopyOption.REPLACE_EXISTING);
      log.info("CoverJobs: {} has its cover", id);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("CoverJobs: {} interrupted", id);
    } catch (Exception e) {
      log.warn("CoverJobs: no cover for {} -- {}", id, e.toString());
    } finally {
      painting.remove(id);
      for (final Path working : new Path[] {png, jpeg, mp3}) {
        try {
          Files.deleteIfExists(working);
        } catch (java.io.IOException e) {
          log.warn("CoverJobs: can't remove {} -- {}", working, e.toString());
        }
      }
    }
  }

  /** Stops painting on shutdown. */
  @PreDestroy
  public void shutdown() {
    executor.shutdownNow();
  }
}
