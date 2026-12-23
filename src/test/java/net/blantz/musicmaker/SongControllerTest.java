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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.SafetyCheck;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;

class SongControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  private final SongJobs jobs = mock(SongJobs.class);
  private final SongStore store = mock(SongStore.class);
  private final CoverJobs covers = mock(CoverJobs.class);
  private final Makers makers = mock(Makers.class);
  // What reads a visitor's words: fine with everything unless a test says otherwise.
  private final SafetyCheck reader = mock(SafetyCheck.class);
  private final Safety safety = Songs.safety(null, reader, makers);
  private final SongController controller =
      new SongController(
          jobs,
          store,
          covers,
          makers,
          Songs.open(makers),
          Songs.shelf(store, jobs, makers),
          Songs.keep(),
          safety);
  private final Song kept = new Song("s1", "T", "L", "s", Songs.dana(), NOW);

  {
    when(store.most()).thenReturn(10);
  }

  @Test
  void choicesAreTheCatalogAndAnOutsideVisitorIsToldHowLongThingsAreKept() {
    final Map<String, Object> outside = new java.util.LinkedHashMap<>(Catalog.choices());
    outside.put("keeping", Map.of("hours", 24, "giftDays", 30));
    outside.put("demo", Map.of("open", true, "link", "../demo/music/", "left", Integer.MAX_VALUE));
    // The page answers a challenge before it starts a song from outside.
    assertThat(controller.proof()).containsOnlyKeys("challenge", "bits").containsEntry("bits", 0);
    when(makers.visiting()).thenReturn(true);
    assertThat(controller.choices()).isEqualTo(outside);
    // Anyone at home, the owner's machine or another, is told none of it.
    when(makers.visiting()).thenReturn(false);
    assertThat(controller.choices()).isEqualTo(Catalog.choices());
  }

  @Test
  void createStartsAJobAndStampsItWithItsMaker() throws Exception {
    when(jobs.submit(Songs.dana())).thenReturn("id-1");
    final ResponseEntity<Map<String, String>> res = controller.create(Songs.dana());
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    assertThat(res.getBody()).containsEntry("id", "id-1");
    org.mockito.Mockito.verify(makers).claim("id-1");
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .remove(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void creatingDropsTheMakersOwnOldestToMakeRoom() throws Exception {
    final Song newer = new Song("s2", "T2", "L", "s", Songs.dana(), NOW);
    when(store.list()).thenReturn(List.of(newer, kept));
    when(makers.past(List.of("s2", "s1"))).thenReturn(List.of("s1"));
    when(jobs.submit(Songs.dana())).thenReturn("id-1");
    controller.create(Songs.dana());
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(store, jobs, makers);
    order.verify(store).remove("s1");
    order.verify(jobs).forget("s1");
    order.verify(makers).forget("s1");
    order.verify(jobs).submit(Songs.dana());
    order.verify(makers).claim("id-1");
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).remove("s2");
  }

  @Test
  void createRefusesASongWithoutAName() throws Exception {
    final ResponseEntity<Map<String, String>> res = controller.create(Songs.bare("", "Brian"));
    assertThat(res.getStatusCode().value()).isEqualTo(400);
    assertThat(res.getBody()).containsEntry("error", "Please say who the song is for.");
    org.mockito.Mockito.verifyNoInteractions(makers, jobs);
  }

  @Test
  void songAnswersTheJobOr404() {
    final SongJobs.Job job = new SongJobs.Job("id-1", SongJobs.Stage.MUSIC, "T", "L", null, null);
    when(jobs.get("id-1")).thenReturn(Optional.of(job));
    when(jobs.get("nope")).thenReturn(Optional.empty());
    assertThat(controller.song("id-1").getBody()).isEqualTo(job);
    assertThat(controller.song("nope").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void deletingRemovesTheSongAndItsJobOr404() throws Exception {
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(store.find("gone")).thenReturn(Optional.empty());
    // Someone else's: refused, and nothing is touched.
    assertThat(controller.delete("s1").getStatusCode().value()).isEqualTo(403);
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).remove("s1");
    org.mockito.Mockito.verify(makers, org.mockito.Mockito.never()).forget("s1");
    when(makers.may("s1")).thenReturn(true);
    when(makers.may("gone")).thenReturn(true);
    assertThat(controller.delete("s1").getStatusCode().value()).isEqualTo(204);
    org.mockito.Mockito.verify(store).remove("s1");
    org.mockito.Mockito.verify(jobs).forget("s1");
    org.mockito.Mockito.verify(makers).forget("s1");
    assertThat(controller.delete("gone").getStatusCode().value()).isEqualTo(404);
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).forget("gone");
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).remove("gone");
  }

  @Test
  void renamingNeedsATitleAndAKeptSong() throws Exception {
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(store.find("gone")).thenReturn(Optional.empty());
    assertThat(controller.rename("s1", Map.of("title", "Mine now")).getStatusCode().value())
        .isEqualTo(403);
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .rename(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    when(makers.may("s1")).thenReturn(true);
    when(makers.may("gone")).thenReturn(true);
    assertThat(controller.rename("s1", Map.of("title", " New\nname ")).getStatusCode().value())
        .isEqualTo(204);
    org.mockito.Mockito.verify(store).rename("s1", "New name");
    org.mockito.Mockito.verify(jobs).forget("s1");
    assertThat(controller.rename("s1", Map.of("title", "")).getStatusCode().value()).isEqualTo(400);
    assertThat(controller.rename("s1", Map.of()).getStatusCode().value()).isEqualTo(400);
    assertThat(controller.rename("gone", Map.of("title", "x")).getStatusCode().value())
        .isEqualTo(404);
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).forget("gone");
  }

  @Test
  void songsListsWhatWasKept() {
    when(store.list())
        .thenReturn(
            List.of(
                new Song("id-1", "T", "L", "s", Songs.dana(), NOW),
                new Song("id-2", "U", "L", "s", Songs.dana(), NOW)));
    when(makers.by("id-1")).thenReturn("Ann");
    when(makers.by("id-2")).thenReturn("");
    when(makers.may("id-1")).thenReturn(true);
    assertThat(controller.songs())
        .containsExactly(
            Map.of(
                "id",
                "id-1",
                "title",
                "T",
                "to",
                "Dana",
                "by",
                "Ann",
                "mine",
                true,
                "created",
                "2026-12-04T10:00:00Z"),
            Map.of(
                "id",
                "id-2",
                "title",
                "U",
                "to",
                "Dana",
                "by",
                "",
                "mine",
                false,
                "created",
                "2026-12-04T10:00:00Z"));
  }

  @Test
  void audioIsServedUnderTheSongsTitle() {
    final Path mp3 = Path.of("/songs/id-1.mp3");
    when(store.audio("id-1")).thenReturn(Optional.of(mp3));
    when(store.find("id-1"))
        .thenReturn(
            Optional.of(new Song("id-1", "Dana's \"Day\": 1/2", "L", "s", Songs.dana(), NOW)));

    final ResponseEntity<FileSystemResource> res = controller.audio("id-1");

    assertThat(res.getStatusCode().value()).isEqualTo(200);
    assertThat(res.getHeaders().getContentType()).hasToString("audio/mpeg");
    assertThat(res.getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("inline; filename=\"Dana's Day 12.mp3\"");
    assertThat(res.getBody().getPath()).isEqualTo(mp3.toString());
  }

  @Test
  void audioWithoutATitleIsNamedSongAndMissingAudioIs404() {
    when(store.audio("id-1")).thenReturn(Optional.of(Path.of("/songs/id-1.mp3")));
    when(store.find("id-1")).thenReturn(Optional.empty());
    assertThat(controller.audio("id-1").getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("inline; filename=\"song.mp3\"");

    when(store.audio("nope")).thenReturn(Optional.empty());
    assertThat(controller.audio("nope").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void theCoverIsServedOnceItIsPainted() {
    final Path jpeg = Path.of("/songs/id-1.jpg");
    when(covers.state("id-1")).thenReturn(CoverJobs.State.READY);
    when(store.cover("id-1")).thenReturn(Optional.of(jpeg));
    final ResponseEntity<FileSystemResource> res = controller.cover("id-1");
    assertThat(res.getStatusCode().value()).isEqualTo(200);
    assertThat(res.getHeaders().getContentType()).hasToString("image/jpeg");
    assertThat(res.getHeaders().getCacheControl()).isEqualTo("max-age=2592000");
    assertThat(res.getBody().getPath()).isEqualTo(jpeg.toString());
  }

  @Test
  void aCoverBeingPaintedIs202AndNoCoverIs404() {
    when(covers.state("id-1")).thenReturn(CoverJobs.State.PAINTING);
    assertThat(controller.cover("id-1").getStatusCode().value()).isEqualTo(202);
    when(covers.state("id-2")).thenReturn(CoverJobs.State.NONE);
    when(store.cover("id-2")).thenReturn(Optional.empty());
    assertThat(controller.cover("id-2").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void aSongTheGateRefusesIsNotStartedAndNothingIsDropped() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final SongController held =
        new SongController(
            jobs,
            store,
            covers,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            Songs.keep(),
            safety);
    final Song newer = new Song("s2", "T2", "L", "s", Songs.dana(), NOW);
    when(store.list()).thenReturn(List.of(newer, kept));
    when(makers.past(List.of("s2", "s1"))).thenReturn(List.of("s1"));
    when(jobs.unfinished()).thenReturn(List.of("j1", "j2", "j3"));
    // Two kept, one of them given up, three in the making: four held, of ten.
    when(gate.start(List.of("j1", "j2", "j3"), 4, 10)).thenReturn(FairShare.TOO_MANY);
    final ResponseEntity<Map<String, String>> res = held.create(Songs.dana());
    assertThat(res.getStatusCode().value()).isEqualTo(429);
    assertThat(res.getBody()).containsExactly(Map.entry("error", FairShare.TOO_MANY));
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .remove(org.mockito.ArgumentMatchers.any());
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never())
        .submit(org.mockito.ArgumentMatchers.any());
    org.mockito.Mockito.verify(makers, org.mockito.Mockito.never())
        .claim(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void aSongWithoutANameIsRefusedBeforeTheGateCountsIt() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final SongController held =
        new SongController(
            jobs,
            store,
            covers,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            Songs.keep(),
            safety);
    assertThat(held.create(Songs.bare("", "Brian")).getStatusCode().value()).isEqualTo(400);
    org.mockito.Mockito.verifyNoInteractions(gate);
  }

  @Test
  void noSongIsStartedOnceTheShelfIsFull() throws Exception {
    when(store.most()).thenReturn(2);
    final Song newer = new Song("s2", "T2", "L", "s", Songs.dana(), NOW);
    when(store.list()).thenReturn(List.of(newer, kept));
    final ResponseEntity<Map<String, String>> res = controller.create(Songs.dana());
    assertThat(res.getStatusCode().value()).isEqualTo(429);
    assertThat(res.getBody()).containsEntry("error", FairShare.FULL);
    // The maker's own oldest making room is what lets one more in.
    when(makers.past(List.of("s2", "s1"))).thenReturn(List.of("s1"));
    when(jobs.submit(Songs.dana())).thenReturn("id-1");
    assertThat(controller.create(Songs.dana()).getStatusCode().value()).isEqualTo(202);
  }

  @Test
  void onAFullShelfAnOutsideSongPastItsDayGivesWayOldestFirst() throws Exception {
    when(store.most()).thenReturn(3);
    final java.time.Instant now = Songs.SHELF_NOW;
    final Song fresh = new Song("s4", "T", "L", "s", Songs.dana(), now.minusSeconds(3600));
    final Song day = new Song("s3", "T", "L", "s", Songs.dana(), now.minusSeconds(25 * 3600));
    final Song older = new Song("s2", "T", "L", "s", Songs.dana(), now.minusSeconds(50 * 3600));
    when(store.list()).thenReturn(List.of(fresh, day, older));
    when(makers.outside("s4")).thenReturn(true);
    when(jobs.submit(Songs.dana())).thenReturn("id-1");
    // The only one from outside is under a day old: nothing gives way.
    assertThat(controller.create(Songs.dana()).getBody()).containsEntry("error", FairShare.FULL);
    when(makers.outside("s3")).thenReturn(true);
    when(makers.outside("s2")).thenReturn(true);
    assertThat(controller.create(Songs.dana()).getStatusCode().value()).isEqualTo(202);
    // One was needed: the oldest went, with its job and its maker, and the other stayed.
    org.mockito.Mockito.verify(store).remove("s2");
    org.mockito.Mockito.verify(jobs).forget("s2");
    org.mockito.Mockito.verify(makers).forget("s2");
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).remove("s3");
  }

  @Test
  void nothingGivesWayForASongThatIsRefused() throws Exception {
    when(store.most()).thenReturn(1);
    final Song old =
        new Song("s2", "T", "L", "s", Songs.dana(), Songs.SHELF_NOW.minusSeconds(50 * 3600));
    when(store.list()).thenReturn(List.of(old));
    when(makers.outside("s2")).thenReturn(true);
    when(jobs.unfinished()).thenReturn(List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j"));
    assertThat(controller.create(Songs.dana()).getStatusCode().value()).isEqualTo(429);
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .remove(org.mockito.ArgumentMatchers.any());
  }

  // -- Safety (cluster-build#51) ------------------------------------------------------------------

  private static SafetyCheck.Verdict verdict(final SafetyCheck.State state, final String... found) {
    return new SafetyCheck.Verdict(state, List.of(found), "note");
  }

  private static String[] anyWords() {
    return org.mockito.ArgumentMatchers.any(String[].class);
  }

  @Test
  void aVisitorsAnswersAreReadBeforeASongIsStartedAndWhoAskedIsRecorded() throws Exception {
    when(makers.visiting()).thenReturn(true);
    when(makers.keyOf("id-1")).thenReturn("hash");
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.OK));
    when(jobs.submit(Songs.dana(), true)).thenReturn("id-1");
    assertThat(controller.create(Songs.dana()).getBody()).containsEntry("id", "id-1");
    // Every answer that is free text, and none of the choices from a list ("country", "male").
    org.mockito.Mockito.verify(reader)
        .words(
            "Dana",
            "Brian",
            "",
            "",
            "Birthday",
            "sister",
            "",
            "shared a bunk bed in Ohio",
            "her laugh",
            "loves kayaking",
            "a red kayak on a lake",
            "her ex Kevin");
    // The lyrics and the cover are looked at in the job.
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(reader, jobs, makers);
    order.verify(reader).words(anyWords());
    order.verify(jobs).submit(Songs.dana(), true);
    order.verify(makers).claim("id-1");
    order.verify(makers).keyOf("id-1");
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).submit(Songs.dana());
    assertThat(safety.record("id-1"))
        .contains(
            new net.blantz.appcommons.MakerRecords.Entry(
                "id-1", Songs.SHELF_NOW, Songs.FROM, "hash", "song"));
  }

  @Test
  void aStyleAndPronunciationsAVisitorTypedAreReadToo() throws Exception {
    when(makers.visiting()).thenReturn(true);
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.OK));
    final SongRequest typed =
        new SongRequest(
            "Dana",
            "Brian",
            "DAY-nuh",
            "BRY-un",
            "",
            "",
            "sea shanty",
            "male",
            "funny",
            "upbeat",
            "medium",
            "",
            "",
            "",
            "",
            "plenty",
            "");
    when(jobs.submit(typed, true)).thenReturn("id-1");
    assertThat(controller.create(typed).getStatusCode().value()).isEqualTo(202);
    org.mockito.Mockito.verify(reader)
        .words("Dana", "Brian", "DAY-nuh", "BRY-un", "", "", "sea shanty", "", "", "", "", "");
  }

  @Test
  void answersThatCantBeUsedStartNothingAndCostNoneOfTheVisitorsShare() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final SongController held =
        new SongController(
            jobs,
            store,
            covers,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            Songs.keep(),
            safety);
    when(makers.visiting()).thenReturn(true);
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.REFUSED, "sexual"));
    final ResponseEntity<Map<String, String>> refused = held.create(Songs.dana());
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.UNKNOWN));
    final ResponseEntity<Map<String, String>> unchecked = held.create(Songs.dana());
    assertThat(unchecked.getStatusCode().value()).isEqualTo(400);
    assertThat(unchecked.getBody()).isEqualTo(Map.of("error", Safety.WORDS_UNCHECKED));
    org.mockito.Mockito.verifyNoInteractions(gate, jobs);
    org.mockito.Mockito.verify(makers, org.mockito.Mockito.never())
        .claim(org.mockito.ArgumentMatchers.any());
    org.mockito.Mockito.verify(makers, org.mockito.Mockito.never())
        .keyOf(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void theHomeNetworksAnswersAndSongsAreNotChecked() throws Exception {
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.REFUSED, "hate"));
    when(jobs.submit(Songs.dana())).thenReturn("id-1");
    assertThat(controller.create(Songs.dana()).getStatusCode().value()).isEqualTo(202);
    org.mockito.Mockito.verify(jobs).submit(Songs.dana());
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never())
        .submit(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean());
    // It renames unread too, and is recorded all the same.
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(makers.may("s1")).thenReturn(true);
    assertThat(controller.rename("s1", Map.of("title", "New")).getStatusCode().value())
        .isEqualTo(204);
    org.mockito.Mockito.verifyNoInteractions(reader);
    assertThat(safety.record("id-1")).isPresent();
  }

  @Test
  void aVisitorsNewNameIsReadBeforeTheSongIsRenamed() throws Exception {
    when(makers.visiting()).thenReturn(true);
    when(makers.may("s1")).thenReturn(true);
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.REFUSED, "hate"));
    final ResponseEntity<Map<String, String>> refused =
        controller.rename("s1", Map.of("title", " New\nname "));
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    org.mockito.Mockito.verify(reader).words("New name");
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .rename(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).forget("s1");
    when(reader.words(anyWords())).thenReturn(verdict(SafetyCheck.State.OK));
    final ResponseEntity<Map<String, String>> renamed =
        controller.rename("s1", Map.of("title", "New name"));
    assertThat(renamed.getStatusCode().value()).isEqualTo(204);
    assertThat(renamed.getBody()).isNull();
    org.mockito.Mockito.verify(store).rename("s1", "New name");
    // Someone else's song is refused before the model is asked about it.
    when(makers.may("s1")).thenReturn(false);
    assertThat(controller.rename("s1", Map.of("title", "Theirs")).getStatusCode().value())
        .isEqualTo(403);
    org.mockito.Mockito.verify(reader, org.mockito.Mockito.never()).words("Theirs");
  }

  @Test
  void aReportedSongIsHiddenFromEveryoneButTheOwner() throws Exception {
    when(store.list()).thenReturn(List.of(kept));
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(store.audio("s1")).thenReturn(Optional.of(Path.of("/songs/s1.mp3")));
    when(store.cover("s1")).thenReturn(Optional.of(Path.of("/songs/s1.jpg")));
    when(jobs.get("s1"))
        .thenReturn(Optional.of(new SongJobs.Job("s1", SongJobs.Stage.DONE, "T", "L", null, NOW)));
    when(makers.may("s1")).thenReturn(true);
    // Nobody reported it: it is listed without a mark.
    assertThat(controller.songs()).hasSize(1);
    assertThat(controller.songs().get(0)).doesNotContainKey("reported").hasSize(6);
    safety.report("s1", "");

    // Gone for everyone, its maker included.
    assertThat(controller.songs()).isEmpty();
    assertThat(controller.song("s1").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.audio("s1").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.cover("s1").getStatusCode().value()).isEqualTo(404);
    when(covers.state("s1")).thenReturn(CoverJobs.State.PAINTING);
    assertThat(controller.cover("s1").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.rename("s1", Map.of("title", "New")).getStatusCode().value())
        .isEqualTo(404);
    org.mockito.Mockito.verify(store, org.mockito.Mockito.never())
        .rename(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

    // The owner still sees it, marked.
    when(makers.admin()).thenReturn(true);
    when(covers.state("s1")).thenReturn(CoverJobs.State.READY);
    assertThat(controller.songs()).hasSize(1);
    assertThat(controller.songs().get(0)).containsEntry("reported", true).hasSize(7);
    assertThat(controller.song("s1").getStatusCode().value()).isEqualTo(200);
    assertThat(controller.audio("s1").getStatusCode().value()).isEqualTo(200);
    assertThat(controller.cover("s1").getStatusCode().value()).isEqualTo(200);
    assertThat(controller.rename("s1", Map.of("title", "New")).getStatusCode().value())
        .isEqualTo(204);
  }

  @Test
  void deletingAReportedSongForgetsItsReport() throws Exception {
    when(store.find("s1")).thenReturn(Optional.of(kept));
    when(makers.may("s1")).thenReturn(true);
    safety.report("s1", "");
    // Its maker may still take it away.
    assertThat(controller.delete("s1").getStatusCode().value()).isEqualTo(204);
    org.mockito.Mockito.verify(store).remove("s1");
    assertThat(safety.hidden("s1")).isFalse();
    assertThat(safety.reports()).isEmpty();
  }
}
