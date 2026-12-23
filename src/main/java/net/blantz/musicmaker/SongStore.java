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
 * Finished songs on disk: {@code <id>.mp3}, {@code <id>.json} (the {@link Song}) and, once it is
 * painted, the cover {@code <id>.jpg}, in {@code music-maker.songs-dir}. Only the newest {@code
 * music-maker.max-songs} are kept.
 */
@Service
public class SongStore {

  private static final Logger log = LoggerFactory.getLogger(SongStore.class);

  /** Ids are UUIDs; nothing else is ever turned into a file name. */
  private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");

  private final Path dir;
  private final int keep;
  private final ObjectMapper mapper;

  /**
   * Creates the store.
   *
   * @param props where songs are kept
   */
  @Autowired
  public SongStore(final MusicMakerProperties props) {
    this(Path.of(props.songsDir()), props.maxSongs());
  }

  SongStore(final Path dir, final int keep) {
    this.dir = dir;
    this.keep = keep;
    this.mapper =
        new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  /**
   * How many songs are kept.
   *
   * @return {@code music-maker.max-songs}
   */
  public int most() {
    return keep;
  }

  /**
   * Keeps a song, and drops the oldest songs past the newest {@code music-maker.max-songs}. The
   * {@link FairShare} starts no song there is no room for, so nothing is dropped here unless two
   * were started in the same instant.
   *
   * @param song the song
   * @param mp3 its audio
   * @throws IOException if it can't be written
   */
  public void save(final Song song, final byte[] mp3) throws IOException {
    Files.createDirectories(dir);
    Files.write(dir.resolve(song.id() + ".mp3"), mp3);
    // The JSON last: a song is listed only once its audio is there.
    Files.write(dir.resolve(song.id() + ".json"), mapper.writeValueAsBytes(song));
    final List<Song> songs = list();
    for (final Song old : songs.subList(Math.min(keep, songs.size()), songs.size())) {
      remove(old.id());
      log.info("SongStore: dropped {} ({}), past the newest {}", old.id(), old.title(), keep);
    }
  }

  /**
   * Gives a kept song another title.
   *
   * @param id the song's id
   * @param title the new title
   * @return false if there is no such song
   * @throws IOException if it can't be written
   */
  public boolean rename(final String id, final String title) throws IOException {
    final Optional<Song> song = find(id);
    if (song.isEmpty()) return false;
    final Song s = song.get();
    Files.write(
        dir.resolve(id + ".json"),
        mapper.writeValueAsBytes(
            new Song(s.id(), title, s.lyrics(), s.style(), s.request(), s.created())));
    return true;
  }

  /**
   * Removes a kept song with its audio and cover.
   *
   * @param id the song's id
   * @return false if there is no such song
   * @throws IOException if a file can't be deleted
   */
  public boolean remove(final String id) throws IOException {
    if (find(id).isEmpty()) return false;
    // The JSON first: a song stops being listed before its audio goes.
    Files.deleteIfExists(dir.resolve(id + ".json"));
    Files.deleteIfExists(dir.resolve(id + ".mp3"));
    Files.deleteIfExists(dir.resolve(id + ".jpg"));
    return true;
  }

  /**
   * A kept song.
   *
   * @param id the song's id
   * @return the song, or empty if there is none (or the id is not one of ours)
   */
  public Optional<Song> find(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    return read(dir.resolve(id + ".json"));
  }

  /**
   * A kept song's audio.
   *
   * @param id the song's id
   * @return the MP3 file, or empty if there is none
   */
  public Optional<Path> audio(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    final Path mp3 = dir.resolve(id + ".mp3");
    return Files.isRegularFile(mp3) ? Optional.of(mp3) : Optional.empty();
  }

  /**
   * A kept song's cover.
   *
   * @param id the song's id
   * @return the JPEG file, or empty if there is none (yet)
   */
  public Optional<Path> cover(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    final Path jpeg = dir.resolve(id + ".jpg");
    return Files.isRegularFile(jpeg) ? Optional.of(jpeg) : Optional.empty();
  }

  /**
   * Where a kept song's files are: the cover painter writes beside them.
   *
   * @param id the song's id
   * @param extension {@code mp3}, {@code jpg} or a working file's
   * @return the path, whether or not the file exists
   */
  Path file(final String id, final String extension) {
    return dir.resolve(id + "." + extension);
  }

  /**
   * The kept songs.
   *
   * @return every readable song, newest first
   */
  public List<Song> list() {
    final List<Song> songs = new ArrayList<>();
    try (Stream<Path> files = Files.list(dir)) {
      files
          .filter(f -> f.getFileName().toString().endsWith(".json"))
          .forEach(f -> read(f).ifPresent(songs::add));
    } catch (IOException e) {
      // No song has been kept yet (the folder is made on the first save), or it can't be read.
      log.debug("SongStore: can't list {} -- {}", dir, e.toString());
    }
    songs.sort(Comparator.comparing(Song::created).reversed());
    return songs;
  }

  private Optional<Song> read(final Path json) {
    try {
      return Optional.of(mapper.readValue(Files.readAllBytes(json), Song.class));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (IOException e) {
      log.warn("SongStore: can't read {} -- {}", json, e.toString());
      return Optional.empty();
    }
  }
}
