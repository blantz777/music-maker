package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lantz.appcommons.GuardedFetcher;
import com.lantz.appcommons.Makers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

class ShowControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
  private static final String ID = "11111111-2222-3333-4444-555555555555";

  @TempDir Path dir;

  private final ShowJobs jobs = mock(ShowJobs.class);
  private final GuardedFetcher fetcher = mock(GuardedFetcher.class);
  private final Makers makers = mock(Makers.class);
  private ShowStore store;
  private ShowController controller;

  @BeforeEach
  void setUp() {
    store = new ShowStore(dir, 3);
    // At most 5 photos.
    controller =
        new ShowController(
            jobs,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            Songs.open(makers),
            Songs.shelf(store, jobs, makers),
            "");
    when(jobs.submit(any())).thenReturn("id-1");
    when(makers.may(any())).thenReturn(true);
    when(makers.by(any())).thenReturn("Ann");
  }

  @Test
  void onlyItsMakerRenamesOrDeletesASlideshow() throws Exception {
    keep();
    when(makers.may(ID)).thenReturn(false);
    assertThat(controller.rename(ID, Map.of("title", "Mine now")).getStatusCode().value())
        .isEqualTo(403);
    assertThat(controller.delete(ID).getStatusCode().value()).isEqualTo(403);
    assertThat(store.find(ID).orElseThrow().title()).isEqualTo("Dana's \"Day\": 1/2");
    verify(jobs, never()).forget(any());
    verify(makers, never()).forget(any());
    assertThat(controller.shows().get(0)).containsEntry("mine", false).containsEntry("by", "Ann");
  }

  @Test
  void creatingStampsTheMakerAndDropsTheirOwnOldest() throws Exception {
    keep();
    when(makers.past(List.of(ID))).thenReturn(List.of(ID));
    controller.create("T", "", file("memo.m4a", 1), "", List.of(file("a.jpg", 3)));
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(jobs, makers);
    order.verify(jobs).forget(ID);
    order.verify(makers).forget(ID);
    order.verify(jobs).submit(any());
    order.verify(makers).claim("id-1");
    assertThat(store.find(ID)).isEmpty();
  }

  private static MultipartFile file(final String name, final int... content) {
    final byte[] bytes = new byte[content.length];
    for (int i = 0; i < content.length; i++) bytes[i] = (byte) content[i];
    return new MockMultipartFile(name, name, null, bytes);
  }

  private ShowJobs.Request submitted() {
    final ArgumentCaptor<ShowJobs.Request> request =
        ArgumentCaptor.forClass(ShowJobs.Request.class);
    verify(jobs).submit(request.capture());
    return request.getValue();
  }

  @Test
  void anUploadWithPhotosStartsAJobFromKeptCopies() throws Exception {
    final ResponseEntity<Map<String, String>> res =
        controller.create(
            "  Road\ttrip ",
            "",
            file("memo.m4a", 1, 2),
            " ",
            List.of(file("a.jpg", 3), file("empty.jpg"), file("b.jpg", 4)));
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    assertThat(res.getBody()).containsEntry("id", "id-1");
    final ShowJobs.Request request = submitted();
    assertThat(request.title()).isEqualTo("Road trip");
    assertThat(request.songId()).isEmpty();
    assertThat(request.about()).isEmpty();
    assertThat(Files.readAllBytes(request.audio())).containsExactly(1, 2);
    assertThat(request.audio().getParent()).isEqualTo(dir.resolve("tmp"));
    assertThat(request.photos()).hasSize(2);
    assertThat(Files.readAllBytes(request.photos().get(0))).containsExactly(3);
    assertThat(Files.readAllBytes(request.photos().get(1))).containsExactly(4);
  }

  @Test
  void aSongNeedsNoUploadAndAnUploadWinsOverASong() throws Exception {
    assertThat(controller.create("", " " + ID + " ", null, "", null).getStatusCode().value())
        .isEqualTo(202);
    final ShowJobs.Request request = submitted();
    assertThat(request).isEqualTo(new ShowJobs.Request("", ID, null, "", List.of()));

    final ShowJobs other = mock(ShowJobs.class);
    when(other.submit(any())).thenReturn("id-2");
    new ShowController(
            other,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            Songs.open(makers),
            Songs.shelf(store, other, makers),
            "")
        .create("", ID, file("memo.m4a", 1), "a road", List.of());
    final ArgumentCaptor<ShowJobs.Request> both = ArgumentCaptor.forClass(ShowJobs.Request.class);
    verify(other).submit(both.capture());
    assertThat(both.getValue().songId()).isEmpty();
    assertThat(both.getValue().audio()).isNotNull();
    assertThat(both.getValue().about()).isEqualTo("a road");
  }

  @Test
  void anUploadWithoutATitleIsNamedAfterItsFile() throws Exception {
    final java.util.function.Function<String, String> named =
        file -> {
          try {
            final ShowJobs other = mock(ShowJobs.class);
            when(other.submit(any())).thenReturn("id-3");
            new ShowController(
                    other,
                    store,
                    Songs.props("l", "m", dir.toString()),
                    fetcher,
                    makers,
                    Songs.open(makers),
                    Songs.shelf(store, other, makers),
                    "")
                .create(" ", "", file(file, 1), "", null);
            final ArgumentCaptor<ShowJobs.Request> sent =
                ArgumentCaptor.forClass(ShowJobs.Request.class);
            verify(other).submit(sent.capture());
            return sent.getValue().title();
          } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
          }
        };
    assertThat(named.apply("Road_trip 2026.final.m4a")).isEqualTo("Road trip 2026.final");
    assertThat(named.apply("C:\\Users\\dana\\Our song.mp3")).isEqualTo("Our song");
    assertThat(named.apply("/tmp/up/memo.wav")).isEqualTo("memo");
    assertThat(named.apply("memo")).isEqualTo("memo");
    assertThat(named.apply(".hidden")).isEqualTo(".hidden");
    assertThat(named.apply("x".repeat(ShowController.TITLE_MAX + 5) + ".mp3"))
        .hasSize(ShowController.TITLE_MAX);
    final MultipartFile nameless = mock(MultipartFile.class);
    when(nameless.getOriginalFilename()).thenReturn(null);
    controller.create("", "", nameless, "", null);
    assertThat(submitted().title()).isEmpty();
  }

  @Test
  void aLinkIsDownloadedAndNamesTheSlideshow() throws Exception {
    when(fetcher.fetch(any(), any()))
        .thenAnswer(
            call -> {
              Files.write(call.<Path>getArgument(1), new byte[] {7, 8});
              return java.net.URI.create("https://cdn.example.com/a/Our_song.mp3?x=1");
            });
    final ResponseEntity<Map<String, String>> res =
        controller.create("", ID, null, " https://example.com/s ", "", null);
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    verify(fetcher).fetch(org.mockito.ArgumentMatchers.eq("https://example.com/s"), any());
    final ShowJobs.Request request = submitted();
    assertThat(request.title()).isEqualTo("Our song");
    assertThat(request.songId()).isEmpty();
    assertThat(Files.readAllBytes(request.audio())).containsExactly(7, 8);
  }

  @Test
  void anUploadWinsOverALinkAndARefusedLinkIsSaid() throws Exception {
    controller.create("T", "", file("memo.m4a", 1), "https://example.com/s.mp3", "", null);
    verify(fetcher, never()).fetch(any(), any());
    assertThat(Files.readAllBytes(submitted().audio())).containsExactly(1);

    final ShowJobs other = mock(ShowJobs.class);
    when(fetcher.fetch(any(), any()))
        .thenThrow(new GuardedFetcher.Refused("That link isn’t on the public internet."));
    final ResponseEntity<Map<String, String>> res =
        new ShowController(
                other,
                store,
                Songs.props("l", "m", dir.toString()),
                fetcher,
                makers,
                Songs.open(makers),
                Songs.shelf(store, other, makers),
                "")
            .create("", "", null, "http://10.0.0.1/x.mp3", "", List.of(file("a.jpg", 3)));
    assertThat(res.getStatusCode().value()).isEqualTo(400);
    assertThat(res.getBody()).containsEntry("error", "That link isn’t on the public internet.");
    verify(other, never()).submit(any());
    try (java.util.stream.Stream<Path> left = Files.list(dir.resolve("tmp"))) {
      assertThat(left.filter(p -> !Files.isDirectory(p)).count()).isEqualTo(1); // the upload above
    }
  }

  @Test
  void renamingNeedsATitleAndAKeptSlideshow() throws Exception {
    keep();
    assertThat(controller.rename(ID, Map.of("title", "  New\tname ")).getStatusCode().value())
        .isEqualTo(204);
    assertThat(store.find(ID).orElseThrow().title()).isEqualTo("New name");
    verify(jobs).forget(ID);
    assertThat(controller.rename(ID, Map.of("title", " ")).getStatusCode().value()).isEqualTo(400);
    assertThat(controller.rename(ID, Map.of()).getStatusCode().value()).isEqualTo(400);
    store.remove(ID);
    assertThat(controller.rename(ID, Map.of("title", "x")).getStatusCode().value()).isEqualTo(404);
    verify(jobs, org.mockito.Mockito.times(1)).forget(ID);
    assertThat(store.find(ID)).isEmpty();
  }

  @Test
  void longTextIsCut() throws Exception {
    controller.create(
        "t".repeat(ShowController.TITLE_MAX + 1),
        ID,
        null,
        "a".repeat(ShowController.ABOUT_MAX - 1) + " b",
        null);
    final ShowJobs.Request request = submitted();
    assertThat(request.title()).hasSize(ShowController.TITLE_MAX);
    assertThat(request.about()).hasSize(ShowController.ABOUT_MAX - 1);
  }

  @Test
  void whatIsMissingIsSaidAndNothingIsKept() throws Exception {
    assertThat(controller.create("", " ", null, "x", null).getBody())
        .containsEntry("error", "Please choose a song or an audio file.");
    assertThat(controller.create("", "", file("empty.mp3"), "x", null).getStatusCode().value())
        .isEqualTo(400);
    final List<MultipartFile> six = new ArrayList<>();
    for (int i = 0; i < 6; i++) six.add(file(i + ".jpg", 1));
    assertThat(controller.create("", ID, null, "", six).getBody())
        .containsEntry("error", "Please choose at most 5 photos.");
    verify(jobs, never()).submit(any());
    assertThat(dir.resolve("tmp")).doesNotExist();
    // Five photos are fine, and so is an upload with only a description, or with nothing at all.
    assertThat(controller.create("", ID, null, "", six.subList(0, 5)).getStatusCode().value())
        .isEqualTo(202);
    assertThat(controller.create("", "", file("a.mp3", 1), "x", null).getStatusCode().value())
        .isEqualTo(202);
    assertThat(
            controller
                .create("", "", file("a.mp3", 1), " ", List.of(file("e.jpg")))
                .getStatusCode()
                .value())
        .isEqualTo(202);
  }

  private void keep() throws Exception {
    final Path folder = store.create(ID);
    Files.write(folder.resolve("audio.mp3"), new byte[] {1});
    Files.write(folder.resolve("slide-0.jpg"), new byte[] {2});
    store.save(new Show(ID, "Dana's \"Day\": 1/2", "", 28.0, 3, false, NOW));
  }

  @Test
  void deletingRemovesTheSlideshowAndItsJobOr404() throws Exception {
    keep();
    assertThat(controller.delete(ID).getStatusCode().value()).isEqualTo(204);
    assertThat(store.find(ID)).isEmpty();
    assertThat(dir.resolve(ID)).doesNotExist();
    org.mockito.Mockito.verify(jobs).forget(ID);
    verify(makers).forget(ID);
    assertThat(controller.delete(ID).getStatusCode().value()).isEqualTo(404);
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.times(1)).forget(ID);
  }

  @Test
  void aRunningJobIsShownAsItStands() {
    when(jobs.get(ID))
        .thenReturn(
            Optional.of(new ShowJobs.Job(ID, ShowJobs.Stage.PICTURES, "T", 1, 4, null, null)));
    final ResponseEntity<Map<String, Object>> res = controller.show(ID);
    assertThat(res.getStatusCode().value()).isEqualTo(200);
    assertThat(res.getBody())
        .containsExactly(
            Map.entry("id", ID),
            Map.entry("stage", ShowJobs.Stage.PICTURES),
            Map.entry("title", "T"),
            Map.entry("done", 1),
            Map.entry("total", 4));
    when(jobs.get(ID))
        .thenReturn(
            Optional.of(new ShowJobs.Job(ID, ShowJobs.Stage.ERROR, "T", 0, 0, "Sorry.", NOW)));
    assertThat(controller.show(ID).getBody()).containsEntry("error", "Sorry.").hasSize(6);
    when(jobs.get("nope")).thenReturn(Optional.empty());
    assertThat(controller.show("nope").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void aWaitingJobSaysWhatIsAheadOfIt() {
    when(jobs.get(ID))
        .thenReturn(
            Optional.of(new ShowJobs.Job(ID, ShowJobs.Stage.WAITING, "T", 0, 0, null, null)));
    when(jobs.ahead(ID)).thenReturn(new ShowJobs.Ahead(2, 400));
    assertThat(controller.show(ID).getBody())
        .containsExactly(
            Map.entry("id", ID),
            Map.entry("stage", ShowJobs.Stage.WAITING),
            Map.entry("title", "T"),
            Map.entry("done", 0),
            Map.entry("total", 0),
            Map.entry("ahead", 2),
            Map.entry("wait", 400L));
  }

  @Test
  void aKeptSlideshowComesWithWhatThePlayerNeeds() throws Exception {
    keep();
    when(jobs.get(ID))
        .thenReturn(Optional.of(new ShowJobs.Job(ID, ShowJobs.Stage.DONE, "T", 3, 3, null, NOW)));
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.MAKING);
    assertThat(controller.show(ID).getBody())
        .containsEntry("stage", ShowJobs.Stage.DONE)
        .containsEntry("seconds", 28.0)
        .containsEntry("slides", 3)
        .containsEntry("fade", 1.0)
        .containsEntry("timeline", Timeline.of(28.0, 3))
        .containsEntry("video", ShowJobs.Video.MAKING)
        .doesNotContainKey("link")
        .doesNotContainKey("error");
    final ShowController open =
        new ShowController(
            jobs,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            Songs.open(makers),
            Songs.shelf(store, jobs, makers),
            " https://example.com/music/ ");
    assertThat(open.show(ID).getBody())
        .containsEntry("link", "https://example.com/music/?show=" + ID);
    assertThat(controller.shows())
        .containsExactly(
            Map.of(
                "id",
                ID,
                "title",
                "Dana's \"Day\": 1/2",
                "songId",
                "",
                "slides",
                3,
                "by",
                "Ann",
                "mine",
                true,
                "created",
                "2026-12-11T10:00:00Z"));
  }

  @Test
  void theAudioAndThePicturesAreServedOr404() throws Exception {
    keep();
    final ResponseEntity<FileSystemResource> audio = controller.audio(ID);
    assertThat(audio.getStatusCode().value()).isEqualTo(200);
    assertThat(audio.getHeaders().getContentType()).hasToString("audio/mpeg");
    assertThat(audio.getHeaders().getCacheControl()).isEqualTo("max-age=2592000");
    assertThat(audio.getBody().getPath())
        .isEqualTo(dir.resolve(ID).resolve("audio.mp3").toString());
    final ResponseEntity<FileSystemResource> slide = controller.slide(ID, 0);
    assertThat(slide.getHeaders().getContentType()).hasToString("image/jpeg");
    assertThat(slide.getBody().getPath())
        .isEqualTo(dir.resolve(ID).resolve("slide-0.jpg").toString());
    assertThat(controller.slide(ID, 1).getStatusCode().value()).isEqualTo(404);
    assertThat(controller.audio("nope").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void theVideoIsStartedThenServedUnderTheSlideshowsTitle() throws Exception {
    keep();
    when(jobs.film(ID)).thenReturn(true);
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.MAKING);
    final ResponseEntity<Map<String, Object>> started = controller.film(ID);
    assertThat(started.getStatusCode().value()).isEqualTo(202);
    assertThat(started.getBody()).containsExactly(Map.entry("video", ShowJobs.Video.MAKING));
    assertThat(controller.film("nope").getStatusCode().value()).isEqualTo(404);
    assertThat(controller.video(ID).getStatusCode().value()).isEqualTo(404);

    Files.write(dir.resolve(ID).resolve("video.mp4"), new byte[] {4});
    final ResponseEntity<FileSystemResource> video = controller.video(ID);
    assertThat(video.getStatusCode().value()).isEqualTo(200);
    assertThat(video.getHeaders().getContentType()).hasToString("video/mp4");
    assertThat(video.getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("attachment; filename=\"Dana's Day 12.mp4\"");
    assertThat(video.getBody().getPath())
        .isEqualTo(dir.resolve(ID).resolve("video.mp4").toString());

    store.save(new Show(ID, "?!", "", 28.0, 3, false, NOW));
    assertThat(controller.video(ID).getHeaders().getFirst("Content-Disposition"))
        .isEqualTo("attachment; filename=\"slideshow.mp4\"");
  }

  @Test
  void aSlideshowTheGateRefusesKeepsNoUploadAndFetchesNoLink() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final ShowController held =
        new ShowController(
            jobs,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            "");
    keep();
    when(jobs.unfinished()).thenReturn(List.of("j1"));
    when(makers.past(List.of(ID))).thenReturn(List.of(ID));
    // One kept and given up, one in the making: one held, of three.
    when(gate.start(List.of("j1"), 1, 3)).thenReturn(FairShare.YOURS);
    final ResponseEntity<Map<String, String>> uploaded =
        held.create("T", "", file("a.mp3", 1), "", List.of(file("a.jpg", 2)));
    assertThat(uploaded.getStatusCode().value()).isEqualTo(429);
    assertThat(uploaded.getBody()).containsExactly(Map.entry("error", FairShare.YOURS));
    assertThat(
            held.create("T", "", null, "https://example.com/a.mp3", "", null)
                .getStatusCode()
                .value())
        .isEqualTo(429);
    assertThat(dir.resolve("tmp")).doesNotExist();
    org.mockito.Mockito.verifyNoInteractions(fetcher);
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).submit(any());
    // Nothing of the maker's own was dropped for a slideshow that was not started.
    assertThat(store.find(ID)).isPresent();
  }

  @Test
  void aSlideshowWithNothingToPlayIsRefusedBeforeTheGateCountsIt() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final ShowController held =
        new ShowController(
            jobs,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            "");
    assertThat(held.create("T", "", null, "", null).getStatusCode().value()).isEqualTo(400);
    org.mockito.Mockito.verifyNoInteractions(gate);
  }

  @Test
  void onlySoManyVideosWaitToBeMade() throws Exception {
    final FairShare gate = mock(FairShare.class);
    final ShowController held =
        new ShowController(
            jobs,
            store,
            Songs.props("l", "m", dir.toString()),
            fetcher,
            makers,
            gate,
            Songs.shelf(store, jobs, makers),
            "");
    keep();
    when(jobs.film(ID)).thenReturn(true);
    when(jobs.filming()).thenReturn(3);
    when(gate.film(3)).thenReturn(FairShare.BUSY);
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.NONE);
    final ResponseEntity<Map<String, Object>> refused = held.film(ID);
    assertThat(refused.getStatusCode().value()).isEqualTo(429);
    assertThat(refused.getBody()).containsExactly(Map.entry("error", FairShare.BUSY));
    org.mockito.Mockito.verify(jobs, org.mockito.Mockito.never()).film(any());
    // One that isn't kept is still "no such slideshow", whatever waits.
    assertThat(held.film("nope").getStatusCode().value()).isEqualTo(404);
    // One being made, or made already, is answered as before: asking again costs nothing.
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.MAKING);
    assertThat(held.film(ID).getStatusCode().value()).isEqualTo(202);
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.READY);
    assertThat(held.film(ID).getStatusCode().value()).isEqualTo(202);
  }

  @Test
  void onAFullShelfAnOutsideSlideshowPastItsDayGivesWay() throws Exception {
    // Room for three: two from outside, one of them past its day, and one from home.
    final java.time.Instant now = Songs.SHELF_NOW;
    final String[] ids = new String[3];
    for (int i = 0; i < 3; i++) {
      ids[i] = "00000000-0000-0000-0000-00000000000" + i;
      store.create(ids[i]);
      store.save(new Show(ids[i], "T", "", 28.0, 3, false, now.minusSeconds((i + 1) * 20L * 3600)));
    }
    when(makers.outside(ids[0])).thenReturn(true);
    assertThat(
            controller.create("T", "", file("a.mp3", 1), "", List.of(file("a.jpg", 2))).getBody())
        .containsEntry("error", FairShare.FULL);
    when(makers.outside(ids[1])).thenReturn(true);
    assertThat(
            controller
                .create("T", "", file("a.mp3", 1), "", List.of(file("a.jpg", 2)))
                .getStatusCode()
                .value())
        .isEqualTo(202);
    assertThat(store.find(ids[1])).isEmpty();
    assertThat(store.find(ids[0])).isPresent();
    assertThat(store.find(ids[2])).isPresent();
    verify(jobs).forget(ids[1]);
    verify(makers).forget(ids[1]);
  }
}
