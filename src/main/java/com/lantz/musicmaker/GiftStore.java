package com.lantz.musicmaker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Gift pages on disk: {@code <id>.json} (the {@link Gift}) in the folder {@code gifts} inside
 * {@code music-maker.songs-dir}. A gift only points at its song and slideshow; it plays for as long
 * as they are kept.
 */
@Service
public class GiftStore {

  private static final Logger log = LoggerFactory.getLogger(GiftStore.class);

  /** Ids are UUIDs; nothing else is ever turned into a file name. */
  private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");

  private final Path dir;
  private final ObjectMapper mapper;

  /**
   * Creates the store.
   *
   * @param props where songs are kept
   */
  @Autowired
  public GiftStore(final MusicMakerProperties props) {
    this(Path.of(props.songsDir(), "gifts"));
  }

  GiftStore(final Path dir) {
    this.dir = dir;
    this.mapper =
        new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  /**
   * Keeps a gift.
   *
   * @param gift the gift
   * @throws IOException if it can't be written
   */
  public void save(final Gift gift) throws IOException {
    Files.createDirectories(dir);
    Files.write(dir.resolve(gift.id() + ".json"), mapper.writeValueAsBytes(gift));
  }

  /**
   * A kept gift.
   *
   * @param id the gift's id
   * @return the gift, or empty if there is none (or the id is not one of ours)
   */
  public Optional<Gift> find(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    final Path json = dir.resolve(id + ".json");
    try {
      return Optional.of(mapper.readValue(Files.readAllBytes(json), Gift.class));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (IOException e) {
      log.warn("GiftStore: can't read {} -- {}", json, e.toString());
      return Optional.empty();
    }
  }
}
