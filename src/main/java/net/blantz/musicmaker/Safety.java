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

import io.micrometer.core.instrument.Metrics;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.blantz.appcommons.AddressLimiter;
import net.blantz.appcommons.MakerRecords;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.Reports;
import net.blantz.appcommons.SafetyCheck;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * What keeps a stranger's words and photos fit for a public page (cluster-build#51): what a visitor
 * from outside types, the lyrics written from it, every photo they send and every picture painted
 * for them are checked before anyone else sees them; anyone may report a song, slideshow or gift
 * page, which hides it at once; and who made what is recorded for the owner. A check that can't be
 * made refuses: from outside, nothing is shown unchecked. The home network is not checked. Audio a
 * visitor sends is not checked either: no model here listens for what a recording must not say.
 */
@Component
public class Safety {

  /** A check that said no, or couldn't be made: its message is the sentence for the maker. */
  public static final class Refused extends IOException {
    private static final long serialVersionUID = 1L;

    private final String sentence;

    Refused(final String sentence) {
      super(sentence);
      this.sentence = sentence;
    }

    /**
     * What to tell the maker.
     *
     * @return the sentence
     */
    public String sentence() {
      return sentence;
    }
  }

  static final String WORDS_REFUSED =
      "Those words can't be used here. Please change them and try again.";
  static final String WORDS_UNCHECKED =
      "The words couldn't be checked just now. Please try again in a few minutes.";
  static final String NAME_REFUSED =
      "That name can't be used here. Please change your name and try again.";
  static final String NAME_UNCHECKED =
      "Your name couldn't be checked just now. Please try again in a few minutes.";
  static final String LYRICS_REFUSED =
      "The lyrics that came out can't be sung here. Please change your answers and try again.";
  static final String LYRICS_UNCHECKED =
      "The lyrics couldn't be checked just now. Please try again in a few minutes.";
  static final String PHOTO_REFUSED =
      "One of those photos can't be used here. Please leave it out and try again.";
  static final String PHOTO_UNCHECKED =
      "The photos couldn't be checked just now. Please try again in a few minutes.";
  static final String RESULT_REFUSED =
      "A picture that came out can't be shown here. Please try again with other words.";
  static final String RESULT_UNCHECKED =
      "The pictures couldn't be checked just now. Please try again in a few minutes.";

  private static final Logger log = LoggerFactory.getLogger(Safety.class);
  private static final String APP = "music-maker";

  private final @Nullable SafetyCheck check;
  private final @Nullable SafetyCheck wordsCheck;
  private final Reports reports;
  private final MakerRecords records;
  private final Makers makers;
  private final Predicate<String> kept;
  private final AddressLimiter reporters;
  private final Supplier<String> address;

  /**
   * Creates it from the settings.
   *
   * @param use the settings
   * @param songs the kept songs
   * @param shows the kept slideshows
   * @param gifts the gift pages
   * @param makers knows who is asking, and who made what
   */
  @Autowired
  public Safety(
      final SafetyUse use,
      final SongStore songs,
      final ShowStore shows,
      final GiftStore gifts,
      final Makers makers) {
    this(
        use.enabled()
            ? new SafetyCheck(use.url(), Duration.ofSeconds(use.pictureTimeoutSeconds()))
            : null,
        use.enabled()
            ? new SafetyCheck(use.url(), Duration.ofSeconds(use.wordsTimeoutSeconds()))
            : null,
        new Reports(Path.of(use.reportsDir())),
        new MakerRecords(Path.of(use.recordsFile()), Duration.ofDays(use.recordDays())),
        makers,
        id ->
            songs.find(id).isPresent() || shows.find(id).isPresent() || gifts.find(id).isPresent(),
        use.reportsPerAddressPerHour(),
        Clock.systemUTC(),
        FairShare::caller);
    if (!use.enabled()) log.warn("Safety: checks are off (music-maker.safety.enabled=false)");
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  Safety(
      final @Nullable SafetyCheck pictures,
      final @Nullable SafetyCheck words,
      final Reports reports,
      final MakerRecords records,
      final Makers makers,
      final Predicate<String> kept,
      final int reportsPerHour,
      final Clock clock,
      final Supplier<String> address) {
    this.check = pictures;
    this.wordsCheck = words;
    this.reports = reports;
    this.records = records;
    this.makers = makers;
    this.kept = kept;
    this.reporters = new AddressLimiter(reportsPerHour, Duration.ofHours(1), clock::millis);
    this.address = address;
  }

  /**
   * Whether what the current visitor makes is checked: they ask from outside the home network.
   *
   * @return true if it is
   */
  public boolean checked() {
    return makers.visiting();
  }

  /**
   * Checks what the current visitor typed, if they ask from outside.
   *
   * @param words the words; blank ones are left out
   * @return a sentence for the visitor when they can't be used, else {@code null}
   */
  public @Nullable String words(final String... words) {
    return read("words", WORDS_REFUSED, WORDS_UNCHECKED, words);
  }

  /**
   * Checks the name the current visitor makes things under, if they ask from outside: it is shown
   * beside what they make ("by Ann"), so it is read before anything is made under it.
   *
   * @return a sentence for the visitor when it can't be used, else {@code null}
   */
  public @Nullable String makerName() {
    final String name = Makers.Visitor.current().name();
    // A maker who gave no name has none to read.
    return name.isEmpty() ? null : read("name", NAME_REFUSED, NAME_UNCHECKED, name);
  }

  private @Nullable String read(
      final String what, final String refused, final String unchecked, final String... words) {
    if (wordsCheck == null || !makers.visiting()) return null;
    try {
      return say(wordsCheck.words(words), what, refused, unchecked);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return unchecked;
    }
  }

  /**
   * Checks the lyrics written from a visitor's answers.
   *
   * @param title the song's title
   * @param text its lyrics
   * @throws Refused when they can't be sung
   * @throws InterruptedException if interrupted while waiting
   */
  public void lyrics(final String title, final String text) throws Refused, InterruptedException {
    if (wordsCheck == null) return;
    final String no =
        say(wordsCheck.words(title, text), "lyrics", LYRICS_REFUSED, LYRICS_UNCHECKED);
    if (no != null) throw new Refused(no);
  }

  /**
   * Checks a photo a visitor sent.
   *
   * @param file the photo
   * @throws Refused when it can't be used
   * @throws InterruptedException if interrupted while waiting
   */
  public void photo(final byte[] file) throws Refused, InterruptedException {
    if (check == null) return;
    final String no = say(check.picture(file), "photo", PHOTO_REFUSED, PHOTO_UNCHECKED);
    if (no != null) throw new Refused(no);
  }

  /**
   * Checks a picture painted for a visitor.
   *
   * @param file the picture
   * @throws Refused when it can't be shown
   * @throws InterruptedException if interrupted while waiting
   */
  public void result(final byte[] file) throws Refused, InterruptedException {
    if (check == null) return;
    final String no = say(check.picture(file), "result", RESULT_REFUSED, RESULT_UNCHECKED);
    if (no != null) throw new Refused(no);
  }

  private static @Nullable String say(
      final SafetyCheck.Verdict verdict,
      final String what,
      final String refused,
      final String unchecked) {
    if (verdict.ok()) return null;
    final String why = verdict.refused() ? "refused" : "unchecked";
    // What was found and the model's own sentence; never the visitor's words or picture.
    log.warn("Safety: {} {} {} -- {}", what, why, verdict.found(), verdict.note());
    Metrics.counter("creations.refused", "app", APP, "what", what, "why", why).increment();
    return verdict.refused() ? refused : unchecked;
  }

  /**
   * Records that the current visitor asked for a creation, for the owner alone.
   *
   * @param id the creation's id
   * @param what its kind ("song", "slideshow", "gift")
   */
  public void record(final String id, final String what) {
    records.add(id, address.get(), makers.keyOf(id), what);
  }

  /**
   * A creation's record.
   *
   * @param id the creation's id
   * @return who asked for it, while that is kept
   */
  public Optional<MakerRecords.Entry> record(final String id) {
    return records.find(id);
  }

  /**
   * Whether the current visitor may report one more this hour. The owner always may.
   *
   * @return false when their address has reported as many as it may
   */
  public boolean mayReport() {
    return makers.admin() || reporters.allow(address.get());
  }

  /**
   * Reports a creation for the current visitor: it is hidden from now on.
   *
   * @param id the creation's id
   * @param reason what the visitor wrote
   * @throws IOException if the report can't be kept
   */
  public void report(final String id, final String reason) throws IOException {
    if (reports.report(id, address.get(), reason)) {
      Metrics.counter("creations.reported", "app", APP).increment();
    }
  }

  /**
   * Whether a creation was reported and not put back.
   *
   * @param id the creation's id
   * @return true if only the owner is to see it
   */
  public boolean hidden(final String id) {
    return reports.hidden(id);
  }

  /**
   * Whether the current visitor may see a creation: a reported one is the owner's alone to look at.
   *
   * @param id the creation's id
   * @return false for a reported one, unless the owner asks
   */
  public boolean shown(final String id) {
    return makers.admin() || !reports.hidden(id);
  }

  /**
   * The reports waiting for the owner.
   *
   * @return them, newest first
   */
  public List<Reports.Report> reports() {
    return reports.all();
  }

  /**
   * Puts a reported creation back, or forgets the report of one that is deleted.
   *
   * @param id the creation's id
   * @return whether it was reported
   * @throws IOException if the report can't be removed
   */
  public boolean restore(final String id) throws IOException {
    return reports.clear(id);
  }

  /** Every hour: the reports of creations that are gone go, and the records past their days. */
  @Scheduled(initialDelayString = "PT3M", fixedDelayString = "PT1H")
  public void tidy() {
    for (final Reports.Report report : reports.all()) {
      if (kept.test(report.id())) continue;
      try {
        reports.clear(report.id());
      } catch (IOException e) {
        log.warn("Safety: can't drop the report of {} -- {}", report.id(), e.toString());
      }
    }
    records.prune();
  }
}
