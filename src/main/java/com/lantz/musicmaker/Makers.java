package com.lantz.musicmaker;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Who made each song and slideshow, so that only its maker can rename or delete it.
 *
 * <p>There is no sign-in. A browser makes itself a random key, keeps it, and sends it with every
 * request ({@value #KEY_HEADER}); what it creates is stamped with the key's hash, in a small file
 * of its own ({@code <makers-dir>/<id>.json}), beside the name the visitor gave ({@value
 * #NAME_HEADER}). Everyone sees and plays everything. A request that did not come through the
 * reverse proxy (no {@code X-Forwarded-For}) is from the home network and may change anything,
 * including what was made before there were makers.
 */
@Component
public class Makers {

  /** The header carrying the browser's own key. */
  static final String KEY_HEADER = "X-Maker-Key";

  /** The header carrying the name shown beside what the visitor makes, URL-encoded. */
  static final String NAME_HEADER = "X-Maker-Name";

  /** The longest name shown. */
  static final int NAME_MAX = 40;

  private static final Logger log = LoggerFactory.getLogger(Makers.class);
  private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}");
  private static final Pattern KEY = Pattern.compile("[0-9A-Za-z-]{16,100}");

  /**
   * Whoever sent the current request.
   *
   * @param key the browser's key, or empty
   * @param name the name to show, or empty
   * @param admin whether the request came straight from the home network
   */
  record Visitor(String key, String name, boolean admin) {

    /** The current request's visitor; nobody outside a request. */
    static Visitor current() {
      if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes web)) {
        return new Visitor("", "", false);
      }
      final HttpServletRequest request = web.getRequest();
      final String key = Optional.ofNullable(request.getHeader(KEY_HEADER)).orElse("");
      return new Visitor(
          KEY.matcher(key).matches() ? key : "",
          name(request.getHeader(NAME_HEADER)),
          request.getHeader("X-Forwarded-For") == null);
    }

    private static String name(final String header) {
      if (header == null) return "";
      try {
        return ShowController.clean(URLDecoder.decode(header, StandardCharsets.UTF_8), NAME_MAX);
      } catch (IllegalArgumentException e) {
        return "";
      }
    }
  }

  /** What is kept for a creation: its maker's hashed key, and the name to show. */
  record Maker(String owner, String by) {}

  private final Path dir;
  private final int most;
  private final Supplier<Visitor> visitor;
  private final ObjectMapper mapper = new ObjectMapper();

  /**
   * Creates the makers.
   *
   * @param dir where the makers' files are kept
   * @param most how many songs, and how many slideshows, one maker keeps
   */
  @Autowired
  public Makers(
      @Value("${music-maker.makers-dir:makers}") final String dir,
      @Value("${music-maker.max-per-maker:10}") final int most) {
    this(Path.of(dir), most, Visitor::current);
  }

  Makers(final Path dir, final int most, final Supplier<Visitor> visitor) {
    this.dir = dir;
    this.most = most;
    this.visitor = visitor;
  }

  /**
   * Stamps a new creation with the current visitor. A visitor without a key leaves it without a
   * maker.
   *
   * @param id the creation's id
   */
  public void claim(final String id) {
    final Visitor v = visitor.get();
    if (v.key().isEmpty() || !ID.matcher(id).matches()) return;
    try {
      Files.createDirectories(dir);
      Files.write(file(id), mapper.writeValueAsBytes(new Maker(hash(v.key()), v.name())));
    } catch (IOException e) {
      log.warn("Makers: can't keep the maker of {} -- {}", id, e.toString());
    }
  }

  /**
   * Whether the current visitor may rename or delete a creation: its maker, or the home network.
   *
   * @param id the creation's id
   * @return true if they may
   */
  public boolean may(final String id) {
    final Visitor v = visitor.get();
    return v.admin()
        || !v.key().isEmpty() && find(id).filter(m -> m.owner().equals(hash(v.key()))).isPresent();
  }

  /**
   * The name shown beside a creation.
   *
   * @param id the creation's id
   * @return the name its maker gave, or empty
   */
  public String by(final String id) {
    return find(id).map(Maker::by).orElse("");
  }

  /**
   * Forgets a deleted creation's maker.
   *
   * @param id the creation's id
   */
  public void forget(final String id) {
    if (!ID.matcher(id).matches()) return;
    try {
      Files.deleteIfExists(file(id));
    } catch (IOException e) {
      log.warn("Makers: can't forget the maker of {} -- {}", id, e.toString());
    }
  }

  /**
   * What the current visitor has to give up to make one more: of the kept creations, their own past
   * the newest {@code most - 1}.
   *
   * @param kept the ids of what is kept, newest first
   * @return the ids to drop, oldest last; none for a visitor without a key
   */
  public List<String> past(final List<String> kept) {
    final Visitor v = visitor.get();
    if (v.key().isEmpty()) return List.of();
    final String owner = hash(v.key());
    final List<String> own =
        kept.stream()
            .filter(id -> find(id).filter(m -> m.owner().equals(owner)).isPresent())
            .toList();
    return own.subList(Math.min(Math.max(most - 1, 0), own.size()), own.size());
  }

  private Optional<Maker> find(final String id) {
    if (!ID.matcher(id).matches()) return Optional.empty();
    try {
      return Optional.of(mapper.readValue(Files.readAllBytes(file(id)), Maker.class));
    } catch (IOException e) {
      return Optional.empty();
    }
  }

  private Path file(final String id) {
    return dir.resolve(id + ".json");
  }

  /** The key as it is kept: its SHA-256, so the files never hold a key someone could reuse. */
  static String hash(final String key) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
