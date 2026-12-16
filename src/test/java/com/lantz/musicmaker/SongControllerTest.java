package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lantz.appcommons.Makers;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;

class SongControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

  private final SongJobs jobs = mock(SongJobs.class);
  private final SongStore store = mock(SongStore.class);
  private final CoverJobs covers = mock(CoverJobs.class);
  private final Makers makers = mock(Makers.class);
  private final SongController controller =
      new SongController(jobs, store, covers, makers, Songs.open(makers));
  private final Song kept = new Song("s1", "T", "L", "s", Songs.dana(), NOW);

  {
    when(store.most()).thenReturn(10);
  }

  @Test
  void choicesAreTheCatalog() {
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
    final SongController held = new SongController(jobs, store, covers, makers, gate);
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
    final SongController held = new SongController(jobs, store, covers, makers, gate);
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
}
