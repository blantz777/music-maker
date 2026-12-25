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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Finished slideshows on disk, a folder each in {@code music-maker.shows-dir}: {@code show.json}
 * (the {@link Show}), {@code audio.mp3}, the pictures {@code slide-0.jpg} and up, and {@code
 * video.mp4} once it has been asked for. Only the newest {@code music-maker.max-shows} are kept.
 */
@Service
public class ShowStore {

  private static final Logger log = LoggerFactory.getLogger(ShowStore.class);

  /** Ids are UUIDs; nothing else is ever turned into a folder name. */
  private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");

  private static final String JSON = "show.json";

  /** What the slideshow was made from, beside it. */
  private static final String ANSWERS = "answers.json";

  private final Path dir;
  private final int keep;
  private final ObjectMapper mapper;

  /**
   * Creates the store.
   *
   * @param props where slideshows are kept
   */
  @Autowired
  public ShowStore(final MusicMakerProperties props) {
    this(Path.of(props.showsDir()), props.maxShows());
  }

  ShowStore(final Path dir, final int keep) {
    this.dir = dir;
    this.keep = keep;
    this.mapper =
        new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  /**
   * Makes the folder a slideshow is put together in.
   *
   * @param id the slideshow's id
   * @return the folder
   * @throws IOException if it can't be made
   */
  public Path create(final String id) throws IOException {
    return Files.createDirectories(folder(id));
  }

  /**
   * How many slideshows are kept.
   *
   * @return {@code music-maker.max-shows}
   */
  public int most() {
    return keep;
  }

  /**
   * Removes the uploads an earlier run left behind: the slideshows they were for were in memory
   * only and are gone with it.
   */
  @PostConstruct
  public void clearUploads() {
    for (final Path file : uploads()) {
      try {
        Files.deleteIfExists(file);
      } catch (IOException e) {
        log.warn("ShowStore: can't remove {} -- {}", file, e.toString());
      }
    }
  }

  /**
   * How much uploaded audio and photos wait on disk for their slideshows.
   *
   * @return the bytes in the store's {@code tmp} folder
   */
  public long waitingBytes() {
    long bytes = 0;
    for (final Path file : uploads()) bytes += file.toFile().length();
    return bytes;
  }

  private List<Path> uploads() {
    try (Stream<Path> files = Files.list(dir.resolve("tmp"))) {
      return files.toList();
    } catch (IOException e) {
      // Nothing has been uploaded yet: the folder is made by the first upload.
      return List.of();
    }
  }

  /**
   * A new file for an upload, outside every slideshow.
   *
   * @return an empty file in the store's {@code tmp} folder
   * @throws IOException if it can't be made
   */
  public Path upload() throws IOException {
    return Files.createTempFile(Files.createDirectories(dir.resolve("tmp")), "upload", ".bin");
  }

  /**
   * Keeps what a slideshow was made from, in its folder: it goes when the slideshow does.
   *
   * @param id the slideshow's id
   * @param answers what its maker asked for, and what was made of it
   * @throws IOException if it can't be written
   */
  public void keep(final String id, final ShowAnswers answers) throws IOException {
    Files.write(folder(id).resolve(ANSWERS), mapper.writeValueAsBytes(answers));
  }

  /**
   * What a kept slideshow was made from.
   *
   * @param id the slideshow's id
   * @return the answers, or empty for a slideshow made before they were kept (or an id that is not
   *     one of ours)
   */
  public Optional<ShowAnswers> answers(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    final Path json = dir.resolve(id).resolve(ANSWERS);
    try {
      return Optional.of(mapper.readValue(Files.readAllBytes(json), ShowAnswers.class));
    } catch (java.nio.file.NoSuchFileException e) {
      // Made before answers were kept, or gone with its slideshow.
      return Optional.empty();
    } catch (IOException e) {
      log.warn("ShowStore: can't read {} -- {}", json, e.toString());
      return Optional.empty();
    }
  }

  /**
   * Keeps a slideshow whose files are in its folder, and drops the oldest slideshows past the
   * newest {@code music-maker.max-shows}. The {@link FairShare} starts no slideshow there is no
   * room for, so nothing is dropped here unless two were started in the same instant.
   *
   * @param show the slideshow
   * @throws IOException if it can't be written
   */
  public void save(final Show show) throws IOException {
    // A slideshow is listed only once its JSON is there.
    Files.write(folder(show.id()).resolve(JSON), mapper.writeValueAsBytes(show));
    final List<Show> shows = list();
    for (final Show old : shows.subList(Math.min(keep, shows.size()), shows.size())) {
      remove(old.id());
      log.info("ShowStore: dropped {} ({}), past the newest {}", old.id(), old.title(), keep);
    }
  }

  /**
   * Gives a kept slideshow another title.
   *
   * @param id the slideshow's id
   * @param title the new title
   * @return false if there is no such slideshow
   * @throws IOException if it can't be written
   */
  public boolean rename(final String id, final String title) throws IOException {
    final Optional<Show> show = find(id);
    if (show.isEmpty()) return false;
    final Show s = show.get();
    Files.write(
        folder(id).resolve(JSON),
        mapper.writeValueAsBytes(
            new Show(
                s.id(), title, s.songId(), s.seconds(), s.slides(), s.painted(), s.created())));
    return true;
  }

  /**
   * Removes a slideshow's folder and everything in it.
   *
   * @param id the slideshow's id
   */
  public void remove(final String id) {
    final Path folder = folder(id);
    try {
      // The JSON first: a slideshow stops being listed before its files go.
      Files.deleteIfExists(folder.resolve(JSON));
      try (Stream<Path> files = Files.list(folder)) {
        for (final Path file : files.toList()) Files.deleteIfExists(file);
      }
      Files.deleteIfExists(folder);
    } catch (IOException e) {
      log.warn("ShowStore: can't remove {} -- {}", folder, e.toString());
    }
  }

  /**
   * A kept slideshow.
   *
   * @param id the slideshow's id
   * @return the slideshow, or empty if there is none (or the id is not one of ours)
   */
  public Optional<Show> find(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    return read(dir.resolve(id).resolve(JSON));
  }

  /**
   * A file of a kept slideshow.
   *
   * @param id the slideshow's id
   * @param name {@code audio.mp3}, {@code video.mp4} or {@code slide-<n>.jpg}
   * @return the file, or empty if there is none
   */
  public Optional<Path> file(final String id, final String name) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    final Path file = dir.resolve(id).resolve(name);
    return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
  }

  /**
   * The kept slideshows.
   *
   * @return every readable slideshow, newest first
   */
  public List<Show> list() {
    final List<Show> shows = new ArrayList<>();
    try (Stream<Path> folders = Files.list(dir)) {
      folders.forEach(f -> read(f.resolve(JSON)).ifPresent(shows::add));
    } catch (IOException e) {
      // No slideshow has been kept yet (the folder is made on the first one), or it can't be read.
      log.debug("ShowStore: can't list {} -- {}", dir, e.toString());
    }
    shows.sort(Comparator.comparing(Show::created).reversed());
    return shows;
  }

  /** The folder of a slideshow whose id this service made itself. */
  Path folder(final String id) {
    if (!ID.matcher(id).matches()) throw new IllegalArgumentException("not a slideshow id");
    return dir.resolve(id);
  }

  private Optional<Show> read(final Path json) {
    try {
      return Optional.of(mapper.readValue(Files.readAllBytes(json), Show.class));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (IOException e) {
      log.warn("ShowStore: can't read {} -- {}", json, e.toString());
      return Optional.empty();
    }
  }
}
