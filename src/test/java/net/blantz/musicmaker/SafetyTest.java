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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.blantz.appcommons.MakerRecords;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.Reports;
import net.blantz.appcommons.SafetyCheck;
import net.blantz.appcommons.SafetyCheck.State;
import net.blantz.appcommons.SafetyCheck.Verdict;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafetyTest {

  private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");
  private static final String ID = "0f8fad5b-d9cb-469f-a165-70867728950e";
  private static final byte[] FILE = {1, 2, 3};

  @TempDir Path dir;

  private final SafetyCheck pictures = mock(SafetyCheck.class);
  private final SafetyCheck reader = mock(SafetyCheck.class);
  private final Makers makers = mock(Makers.class);
  private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
  private final AtomicReference<String> from = new AtomicReference<>("203.0.113.7");
  private final Set<String> kept = new HashSet<>();
  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private Safety safety;

  private final Clock clock =
      new Clock() {
        @Override
        public ZoneId getZone() {
          return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
          return this;
        }

        @Override
        public Instant instant() {
          return time.get();
        }

        @Override
        public long millis() {
          return time.get().toEpochMilli();
        }
      };

  @BeforeEach
  void setUp() {
    Metrics.addRegistry(meters);
    when(makers.visiting()).thenReturn(true);
    safety = safety(pictures, reader);
  }

  @AfterEach
  void tearDown() {
    Metrics.removeRegistry(meters);
    // The interrupt a test sets must not reach the next one.
    Thread.interrupted();
  }

  private Safety safety(final SafetyCheck eyes, final SafetyCheck words) {
    return new Safety(
        eyes,
        words,
        new Reports(dir.resolve("reports"), clock),
        new MakerRecords(dir.resolve("records.jsonl"), Duration.ofDays(30), clock),
        makers,
        kept::contains,
        2,
        clock,
        from::get);
  }

  private static Verdict verdict(final State state, final String... found) {
    return new Verdict(state, List.of(found), "note");
  }

  private double refused(final String what, final String why) {
    final var counter =
        meters
            .find("creations.refused")
            .tags("app", "music-maker", "what", what, "why", why)
            .counter();
    return counter == null ? 0 : counter.count();
  }

  private double reported() {
    final var counter = meters.find("creations.reported").tags("app", "music-maker").counter();
    return counter == null ? 0 : counter.count();
  }

  /** Makes the request being answered one from a browser whose maker goes by {@code name}. */
  private static void named(final String name) {
    final org.springframework.mock.web.MockHttpServletRequest request =
        new org.springframework.mock.web.MockHttpServletRequest();
    request.addHeader(
        net.blantz.appcommons.Makers.NAME_HEADER,
        java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8));
    org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
        new org.springframework.web.context.request.ServletRequestAttributes(request));
  }

  @org.junit.jupiter.api.AfterEach
  void noRequest() {
    org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void theNameAVisitorMakesThingsUnderIsReadLikeTheirWords() throws Exception {
    named("Ann of Ohio");
    when(reader.words("Ann of Ohio")).thenReturn(verdict(State.OK));
    assertThat(safety.makerName()).isNull();
    when(reader.words("Ann of Ohio")).thenReturn(verdict(State.REFUSED, "hate"));
    assertThat(safety.makerName()).isEqualTo(Safety.NAME_REFUSED);
    assertThat(refused("name", "refused")).isEqualTo(1.0);
    when(reader.words("Ann of Ohio")).thenReturn(verdict(State.UNKNOWN));
    assertThat(safety.makerName()).isEqualTo(Safety.NAME_UNCHECKED);
    when(reader.words("Ann of Ohio")).thenThrow(new InterruptedException("stopped"));
    assertThat(safety.makerName()).isEqualTo(Safety.NAME_UNCHECKED);
    assertThat(Thread.interrupted()).isTrue();
    // No name, nothing to read.
    noRequest();
    assertThat(safety.makerName()).isNull();
    verify(reader, org.mockito.Mockito.never()).words("");
    named("Ann of Ohio");
    // The home network's names are not read, and neither is any with the checks off.
    when(makers.visiting()).thenReturn(false);
    assertThat(safety.makerName()).isNull();
    when(makers.visiting()).thenReturn(true);
    assertThat(safety(pictures, null).makerName()).isNull();
  }

  @Test
  void wordsThatAreFineSayNothing() throws Exception {
    when(reader.words("a", "b")).thenReturn(verdict(State.OK));
    assertThat(safety.words("a", "b")).isNull();
    verify(reader).words("a", "b");
    assertThat(refused("words", "refused")).isZero();
    assertThat(refused("words", "unchecked")).isZero();
  }

  @Test
  void refusedAndUncheckedWordsEachHaveTheirSentenceAndAreCounted() throws Exception {
    when(reader.words("a")).thenReturn(verdict(State.REFUSED, "hate"));
    assertThat(safety.words("a")).isEqualTo(Safety.WORDS_REFUSED);
    assertThat(refused("words", "refused")).isEqualTo(1.0);
    when(reader.words("a")).thenReturn(verdict(State.UNKNOWN));
    assertThat(safety.words("a")).isEqualTo(Safety.WORDS_UNCHECKED);
    assertThat(refused("words", "unchecked")).isEqualTo(1.0);
    assertThat(refused("words", "refused")).isEqualTo(1.0);
    assertThat(Safety.WORDS_REFUSED).isNotEqualTo(Safety.WORDS_UNCHECKED);
  }

  @Test
  void anInterruptedReadIsUncheckedAndStaysInterrupted() throws Exception {
    when(reader.words("a")).thenThrow(new InterruptedException());
    assertThat(safety.words("a")).isEqualTo(Safety.WORDS_UNCHECKED);
    assertThat(Thread.interrupted()).isTrue();
  }

  @Test
  void onlyAVisitorFromOutsideIsChecked() throws Exception {
    assertThat(safety.checked()).isTrue();
    when(makers.visiting()).thenReturn(false);
    assertThat(safety.checked()).isFalse();
    assertThat(safety.words("anything")).isNull();
    verifyNoInteractions(reader);
  }

  @Test
  void writtenLyricsAreReadTitleAndText() throws Exception {
    when(reader.words("T", "la")).thenReturn(verdict(State.OK));
    safety.lyrics("T", "la");
    verify(reader).words("T", "la");
    when(reader.words("T", "la")).thenReturn(verdict(State.REFUSED, "violence"));
    assertThatThrownBy(() -> safety.lyrics("T", "la"))
        .isInstanceOf(Safety.Refused.class)
        .hasMessage(Safety.LYRICS_REFUSED);
    when(reader.words("T", "la")).thenReturn(verdict(State.UNKNOWN));
    assertThatThrownBy(() -> safety.lyrics("T", "la")).hasMessage(Safety.LYRICS_UNCHECKED);
    assertThat(refused("lyrics", "refused")).isEqualTo(1.0);
    assertThat(refused("lyrics", "unchecked")).isEqualTo(1.0);
    // The job says who is checked: the lyrics are read whoever happens to be asking now.
    when(makers.visiting()).thenReturn(false);
    assertThatThrownBy(() -> safety.lyrics("T", "la")).hasMessage(Safety.LYRICS_UNCHECKED);
  }

  @Test
  void aPhotoOrAResultThatIsFinePasses() throws Exception {
    when(pictures.picture(FILE)).thenReturn(verdict(State.OK));
    safety.photo(FILE);
    safety.result(FILE);
    verify(pictures, times(2)).picture(FILE);
    verify(reader, never()).picture(any());
  }

  @Test
  void aPhotoAndAResultAreRefusedEachWithItsOwnSentence() throws Exception {
    when(pictures.picture(FILE)).thenReturn(verdict(State.REFUSED, "sexual"));
    assertThatThrownBy(() -> safety.photo(FILE))
        .isInstanceOf(Safety.Refused.class)
        .hasMessage(Safety.PHOTO_REFUSED)
        .extracting(e -> ((Safety.Refused) e).sentence())
        .isEqualTo(Safety.PHOTO_REFUSED);
    assertThatThrownBy(() -> safety.result(FILE))
        .isInstanceOf(Safety.Refused.class)
        .hasMessage(Safety.RESULT_REFUSED);
    when(pictures.picture(FILE)).thenReturn(verdict(State.UNKNOWN));
    assertThatThrownBy(() -> safety.photo(FILE)).hasMessage(Safety.PHOTO_UNCHECKED);
    assertThatThrownBy(() -> safety.result(FILE)).hasMessage(Safety.RESULT_UNCHECKED);
    assertThat(refused("photo", "refused")).isEqualTo(1.0);
    assertThat(refused("photo", "unchecked")).isEqualTo(1.0);
    assertThat(refused("result", "refused")).isEqualTo(1.0);
    assertThat(refused("result", "unchecked")).isEqualTo(1.0);
    assertThat(
            List.of(
                Safety.WORDS_REFUSED,
                Safety.WORDS_UNCHECKED,
                Safety.LYRICS_REFUSED,
                Safety.LYRICS_UNCHECKED,
                Safety.PHOTO_REFUSED,
                Safety.PHOTO_UNCHECKED,
                Safety.RESULT_REFUSED,
                Safety.RESULT_UNCHECKED))
        .doesNotHaveDuplicates();
  }

  @Test
  void withTheChecksOffEverythingPasses() throws Exception {
    final Safety off = safety(null, null);
    assertThat(off.words("anything")).isNull();
    off.lyrics("T", "la");
    off.photo(FILE);
    off.result(FILE);
    // Reports and records work all the same.
    off.report(ID, "");
    assertThat(off.hidden(ID)).isTrue();
  }

  @Test
  void aReportHidesCountsOnceAndIsPutBack() throws Exception {
    assertThat(safety.hidden(ID)).isFalse();
    assertThat(safety.shown(ID)).isTrue();
    safety.report(ID, "why");
    assertThat(reported()).isEqualTo(1.0);
    assertThat(safety.hidden(ID)).isTrue();
    assertThat(safety.shown(ID)).isFalse();
    assertThat(safety.reports()).containsExactly(new Reports.Report(ID, NOW, "203.0.113.7", "why"));
    from.set("198.51.100.1");
    safety.report(ID, "again");
    assertThat(reported()).isEqualTo(1.0);
    assertThat(safety.reports()).extracting(Reports.Report::reason).containsExactly("why");
    assertThat(safety.restore(ID)).isTrue();
    assertThat(safety.hidden(ID)).isFalse();
    assertThat(safety.shown(ID)).isTrue();
    assertThat(safety.restore(ID)).isFalse();
  }

  @Test
  void theOwnerStillSeesWhatWasReported() throws Exception {
    safety.report(ID, "");
    when(makers.admin()).thenReturn(true);
    assertThat(safety.shown(ID)).isTrue();
    assertThat(safety.hidden(ID)).isTrue();
  }

  @Test
  void oneAddressReportsOnlySoManyAnHourAndTheOwnerAsManyAsTheyLike() {
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isFalse();
    from.set("198.51.100.1");
    assertThat(safety.mayReport()).isTrue();
    from.set("203.0.113.7");
    time.set(NOW.plus(Duration.ofMinutes(61)));
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isFalse();
    when(makers.admin()).thenReturn(true);
    for (int i = 0; i < 5; i++) assertThat(safety.mayReport()).isTrue();
    // What the owner reports is not counted against the address it came from.
    from.set("192.0.2.1");
    assertThat(safety.mayReport()).isTrue();
    when(makers.admin()).thenReturn(false);
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isTrue();
    assertThat(safety.mayReport()).isFalse();
  }

  @Test
  void whoAskedForWhatIsRecordedWithTheirAddressAndKey() {
    assertThat(safety.record(ID)).isEmpty();
    when(makers.keyOf(ID)).thenReturn("hash");
    safety.record(ID, "song");
    assertThat(safety.record(ID))
        .isEqualTo(Optional.of(new MakerRecords.Entry(ID, NOW, "203.0.113.7", "hash", "song")));
  }

  @Test
  void tidyingDropsReportsOfWhatIsGoneAndOldRecords() throws Exception {
    final String gone = "1f8fad5b-d9cb-469f-a165-70867728950e";
    kept.add(ID);
    safety.report(ID, "");
    safety.report(gone, "");
    safety.record(gone, "song");
    time.set(NOW.plus(Duration.ofDays(31)));
    safety.record(ID, "gift");
    safety.tidy();
    assertThat(safety.hidden(ID)).isTrue();
    assertThat(safety.hidden(gone)).isFalse();
    assertThat(Files.readAllLines(dir.resolve("records.jsonl"))).hasSize(1);
    assertThat(safety.record(ID)).isPresent();
  }

  @Test
  void aReportThatCantBeDroppedIsLeftForNextTime() throws Exception {
    safety.report(ID, "");
    // A folder where the report's file was: it can't be deleted while it holds something.
    final Path file = dir.resolve("reports").resolve(ID + ".json");
    Files.delete(file);
    Files.createDirectories(file.resolve("inside"));
    safety.record("old", "song");
    time.set(NOW.plus(Duration.ofDays(31)));
    safety.tidy();
    // The records are pruned all the same.
    assertThat(Files.readString(dir.resolve("records.jsonl"))).isEmpty();
  }

  @Test
  void theSettingsMakeTheChecksTheFoldersAndTheLimit() throws Exception {
    final SafetyUse use =
        new SafetyUse(
            true,
            "http://127.0.0.1:1/v1/chat/completions",
            1,
            1,
            dir.resolve("r").toString(),
            dir.resolve("rec").resolve("records.jsonl").toString(),
            30,
            1);
    final SongStore songs = mock(SongStore.class);
    final ShowStore shows = mock(ShowStore.class);
    final GiftStore gifts = mock(GiftStore.class);
    final Safety real = new Safety(use, songs, shows, gifts, makers);
    // Nothing answers there: the check can't be made, so it refuses.
    assertThat(real.words("x")).isEqualTo(Safety.WORDS_UNCHECKED);
    final java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
    javax.imageio.ImageIO.write(
        new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB),
        "png",
        png);
    assertThatThrownBy(() -> real.photo(png.toByteArray())).hasMessage(Safety.PHOTO_UNCHECKED);
    final String song = "1f8fad5b-d9cb-469f-a165-70867728950e";
    final String show = "2f8fad5b-d9cb-469f-a165-70867728950e";
    final String gift = "3f8fad5b-d9cb-469f-a165-70867728950e";
    for (final String id : List.of(ID, song, show, gift)) real.report(id, "");
    assertThat(dir.resolve("r").resolve(ID + ".json")).exists();
    real.record(ID, "song");
    assertThat(dir.resolve("rec").resolve("records.jsonl")).exists();
    assertThat(real.record(ID).orElseThrow().when()).isAfter(Instant.now().minusSeconds(60));
    // Outside a request there is no address.
    assertThat(real.record(ID).orElseThrow().address()).isEmpty();
    assertThat(real.mayReport()).isTrue();
    assertThat(real.mayReport()).isFalse();
    // Kept is what any of the three stores still has.
    when(songs.find(song))
        .thenReturn(Optional.of(new Song(song, "T", "L", "s", Songs.dana(), NOW)));
    when(shows.find(show)).thenReturn(Optional.of(new Show(show, "T", "", 1, 1, false, NOW)));
    when(gifts.find(gift)).thenReturn(Optional.of(new Gift(gift, song, "", "B", "", NOW)));
    real.tidy();
    assertThat(real.reports()).extracting(Reports.Report::id).containsOnly(song, show, gift);

    final Safety off =
        new Safety(
            new SafetyUse(false, use.url(), 1, 1, use.reportsDir(), use.recordsFile(), 30, 1),
            songs,
            shows,
            gifts,
            makers);
    assertThat(off.words("x")).isNull();
    off.lyrics("T", "la");
    off.photo(new byte[] {1});
    off.result(new byte[] {1});
  }
}
