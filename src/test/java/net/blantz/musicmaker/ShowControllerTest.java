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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.GuardedFetcher;
import net.blantz.appcommons.Makers;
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
  // What reads a visitor's words: fine with everything unless a test says otherwise.
  private final net.blantz.appcommons.SafetyCheck reader =
      mock(net.blantz.appcommons.SafetyCheck.class);
  private final Safety safety = Songs.safety(null, reader, makers);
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
            safety,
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
    // Where the recording came from is kept with the slideshow: here, the file's name.
    assertThat(request.source()).isEqualTo("memo.m4a");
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
            safety,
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
                    safety,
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
    assertThat(submitted().source()).isEmpty();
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
    // The link as it was given, not the address the download ended at.
    assertThat(request.source()).isEqualTo("https://example.com/s");
  }

  @Test
  void anAppleMusicLinkPlaysItsPreviewAndNamesTheSlideshow() throws Exception {
    when(fetcher.bytes(any()))
        .thenReturn(
            ("{\"results\":[{\"previewUrl\":\"https://audio.example/p.m4a\","
                    + "\"trackName\":\"Hey\",\"artistName\":\"Them\"}]}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    when(fetcher.fetch(any(), any()))
        .thenAnswer(
            call -> {
              Files.write(call.<Path>getArgument(1), new byte[] {1});
              return java.net.URI.create("https://audio.example/p.m4a");
            });
    final ResponseEntity<Map<String, String>> res =
        controller.create("", "", null, "https://music.apple.com/us/album/hey/1?i=22222", "", null);
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    verify(fetcher).fetch(eq("https://audio.example/p.m4a"), any());
    assertThat(submitted().title()).isEqualTo("Hey - Them");
  }

  @Test
  void aLinkToAWebPageIsSaidAndNothingIsKept() throws Exception {
    final Path[] written = new Path[1];
    when(fetcher.fetch(any(), any()))
        .thenAnswer(
            call -> {
              written[0] = call.getArgument(1);
              Files.writeString(written[0], "<html><body>Play it here</body></html>");
              return java.net.URI.create("https://open.example.com/track/1");
            });
    final ResponseEntity<Map<String, String>> res =
        controller.create("", "", null, "https://open.example.com/track/1", "", null);
    assertThat(res.getStatusCode().value()).isEqualTo(400);
    assertThat(res.getBody().get("error")).isEqualTo(ShowController.NOT_AUDIO);
    assertThat(written[0]).doesNotExist();
  }

  @Test
  void anAppleMusicAlbumLinkIsSaid() throws Exception {
    final ResponseEntity<Map<String, String>> res =
        controller.create("", "", null, "https://music.apple.com/us/album/hey/1234567", "", null);
    assertThat(res.getStatusCode().value()).isEqualTo(400);
    assertThat(res.getBody().get("error")).contains("one song");
  }

  @Test
  void anUploadWinsOverALinkAndARefusedLinkIsSaid() throws Exception {
    controller.create("T", "", file("memo.m4a", 1), "https://example.com/s.mp3", "", null);
    verify(fetcher, never()).fetch(any(), any());
    assertThat(Files.readAllBytes(submitted().audio())).containsExactly(1);
    // The upload is where it came from, then, not the link.
    assertThat(submitted().source()).isEqualTo("memo.m4a");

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
                safety,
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
            safety,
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
            safety,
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
            safety,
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
            safety,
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
    when(jobs.video("nope")).thenReturn(ShowJobs.Video.NONE);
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

  // -- Safety (cluster-build#51) ------------------------------------------------------------------

  private static final String SONG = "0f8fad5b-d9cb-469f-a165-70867728950e";

  private static net.blantz.appcommons.SafetyCheck.Verdict verdict(
      final net.blantz.appcommons.SafetyCheck.State state) {
    return new net.blantz.appcommons.SafetyCheck.Verdict(state, List.of(), "note");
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
  void aNameThatCantBeUsedStartsNoSlideshow() throws Exception {
    visiting(net.blantz.appcommons.SafetyCheck.State.OK);
    when(reader.words("Rude Name"))
        .thenReturn(verdict(net.blantz.appcommons.SafetyCheck.State.REFUSED));
    named("Rude Name");
    final ResponseEntity<Map<String, String>> refused =
        controller.create("T", "", file("memo.m4a", 1), "", null);
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.NAME_REFUSED));
    org.mockito.Mockito.verifyNoInteractions(jobs);
    verify(makers, never()).claim(any());
    assertThat(dir.resolve("tmp")).doesNotExist();
  }

  @Test
  void aTitleThatWasNotTypedIsReadAsItWillBeShown() throws Exception {
    visiting(net.blantz.appcommons.SafetyCheck.State.OK);
    // The link reads well; where its redirects end does not.
    when(reader.words("Rude words"))
        .thenReturn(verdict(net.blantz.appcommons.SafetyCheck.State.REFUSED));
    when(fetcher.fetch(any(), any()))
        .thenAnswer(
            call -> {
              Files.write(call.<Path>getArgument(1), new byte[] {7, 8});
              return java.net.URI.create("https://cdn.example.com/Rude_words.mp3");
            });
    final ResponseEntity<Map<String, String>> refused =
        controller.create(
            "", "", null, "https://example.com/fine.mp3", "", List.of(file("a.jpg", 3)));
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    verify(reader).words("", "", "https://example.com/fine.mp3");
    verify(reader).words("Rude words");
    verify(jobs, never()).submit(any(), org.mockito.ArgumentMatchers.anyBoolean());
    // Neither the download nor the photo is kept.
    try (java.util.stream.Stream<Path> left = Files.list(dir.resolve("tmp"))) {
      assertThat(left).isEmpty();
    }
    // A song's slideshow with no title of its own has none to read, and a typed one was read.
    controller.create("", SONG, null, "", "", null);
    controller.create("Typed", SONG, null, "", "", null);
    verify(reader, never()).words("");
    verify(reader, never()).words("Typed");
    // A file's name is read as the title it becomes.
    controller.create("", "", file("My_memo.m4a", 1), "", null);
    verify(reader).words("My memo");
  }

  private void visiting(final net.blantz.appcommons.SafetyCheck.State state) throws Exception {
    when(makers.visiting()).thenReturn(true);
    when(reader.words(any(String[].class))).thenReturn(verdict(state));
    when(jobs.submit(any(), org.mockito.ArgumentMatchers.eq(true))).thenReturn("id-2");
  }

  @Test
  void aVisitorsTitleWishesAndFileNameAreReadBeforeASlideshowIsStarted() throws Exception {
    visiting(net.blantz.appcommons.SafetyCheck.State.OK);
    when(makers.keyOf("id-2")).thenReturn("hash");
    final ResponseEntity<Map<String, String>> res =
        controller.create(" Road\ttrip ", "", file("My_memo.m4a", 1), " warm  colors ", null);
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    assertThat(res.getBody()).containsEntry("id", "id-2");
    verify(reader).words("Road trip", "warm colors", "My_memo.m4a");
    // The photos and painted pictures are looked at in the job.
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(reader, jobs, makers);
    order.verify(reader).words(any(String[].class));
    order.verify(jobs).submit(any(), org.mockito.ArgumentMatchers.eq(true));
    order.verify(makers).claim("id-2");
    order.verify(makers).keyOf("id-2");
    verify(jobs, never()).submit(any());
    assertThat(safety.record("id-2"))
        .contains(
            new net.blantz.appcommons.MakerRecords.Entry(
                "id-2", Songs.SHELF_NOW, Songs.FROM, "hash", "slideshow"));
  }

  @Test
  void aVisitorsLinkIsReadInPlaceOfAFileName() throws Exception {
    visiting(net.blantz.appcommons.SafetyCheck.State.OK);
    when(fetcher.fetch(any(), any()))
        .thenReturn(java.net.URI.create("https://example.com/Our_song.mp3"));
    controller.create("", "", null, " https://example.com/Our_song.mp3 ", "", null);
    verify(reader).words("", "", "https://example.com/Our_song.mp3");
    // A song needs neither.
    controller.create("T", SONG, null, "", "", null);
    verify(reader).words("T", "", "");
  }

  @Test
  void wordsThatCantBeUsedStartNothingKeepNoUploadAndCostNoneOfTheVisitorsShare() throws Exception {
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
            safety,
            "");
    visiting(net.blantz.appcommons.SafetyCheck.State.REFUSED);
    final ResponseEntity<Map<String, String>> refused =
        held.create("T", "", file("memo.m4a", 1), "x", List.of(file("a.jpg", 3)));
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    visiting(net.blantz.appcommons.SafetyCheck.State.UNKNOWN);
    final ResponseEntity<Map<String, String>> unchecked =
        held.create("T", "", null, "https://example.com/a.mp3", "x", null);
    assertThat(unchecked.getStatusCode().value()).isEqualTo(400);
    assertThat(unchecked.getBody()).isEqualTo(Map.of("error", Safety.WORDS_UNCHECKED));
    org.mockito.Mockito.verifyNoInteractions(gate, fetcher);
    verify(jobs, never()).submit(any());
    verify(jobs, never()).submit(any(), org.mockito.ArgumentMatchers.anyBoolean());
    verify(makers, never()).claim(any());
    verify(makers, never()).keyOf(any());
    assertThat(dir.resolve("tmp")).doesNotExist();
  }

  @Test
  void theHomeNetworksWordsAndSlideshowsAreNotChecked() throws Exception {
    when(reader.words(any(String[].class)))
        .thenReturn(verdict(net.blantz.appcommons.SafetyCheck.State.REFUSED));
    assertThat(controller.create("T", "", file("memo.m4a", 1), "x", null).getStatusCode().value())
        .isEqualTo(202);
    verify(jobs).submit(any());
    verify(jobs, never()).submit(any(), org.mockito.ArgumentMatchers.anyBoolean());
    keep();
    assertThat(controller.rename(ID, Map.of("title", "New")).getStatusCode().value())
        .isEqualTo(204);
    org.mockito.Mockito.verifyNoInteractions(reader);
    assertThat(safety.record("id-1").orElseThrow().what()).isEqualTo("slideshow");
  }

  @Test
  void aVisitorsNewNameIsReadBeforeTheSlideshowIsRenamed() throws Exception {
    keep();
    visiting(net.blantz.appcommons.SafetyCheck.State.REFUSED);
    final ResponseEntity<Map<String, String>> refused =
        controller.rename(ID, Map.of("title", " New\nname "));
    assertThat(refused.getStatusCode().value()).isEqualTo(400);
    assertThat(refused.getBody()).isEqualTo(Map.of("error", Safety.WORDS_REFUSED));
    verify(reader).words("New name");
    assertThat(store.find(ID).orElseThrow().title()).isEqualTo("Dana's \"Day\": 1/2");
    verify(jobs, never()).forget(any());
    visiting(net.blantz.appcommons.SafetyCheck.State.OK);
    final ResponseEntity<Map<String, String>> renamed =
        controller.rename(ID, Map.of("title", "New name"));
    assertThat(renamed.getStatusCode().value()).isEqualTo(204);
    assertThat(renamed.getBody()).isNull();
    assertThat(store.find(ID).orElseThrow().title()).isEqualTo("New name");
    // Someone else's slideshow is refused before the model is asked about it.
    when(makers.may(ID)).thenReturn(false);
    assertThat(controller.rename(ID, Map.of("title", "Theirs")).getStatusCode().value())
        .isEqualTo(403);
    verify(reader, never()).words("Theirs");
  }

  private void assertHidden() throws Exception {
    org.mockito.Mockito.clearInvocations(jobs);
    assertThat(controller.shows()).isEmpty();
    assertThat(controller.show(ID).getStatusCode().value()).isEqualTo(404);
    assertThat(controller.audio(ID).getStatusCode().value()).isEqualTo(404);
    assertThat(controller.slide(ID, 0).getStatusCode().value()).isEqualTo(404);
    assertThat(controller.video(ID).getStatusCode().value()).isEqualTo(404);
    assertThat(controller.film(ID).getStatusCode().value()).isEqualTo(404);
    verify(jobs, never()).film(any());
    assertThat(controller.rename(ID, Map.of("title", "New")).getStatusCode().value())
        .isEqualTo(404);
    assertThat(store.find(ID).orElseThrow().title()).isNotEqualTo("New");
  }

  private void assertShown() throws Exception {
    assertThat(controller.shows()).hasSize(1);
    assertThat(controller.show(ID).getStatusCode().value()).isEqualTo(200);
    assertThat(controller.audio(ID).getStatusCode().value()).isEqualTo(200);
    assertThat(controller.slide(ID, 0).getStatusCode().value()).isEqualTo(200);
    assertThat(controller.video(ID).getStatusCode().value()).isEqualTo(200);
    assertThat(controller.film(ID).getStatusCode().value()).isEqualTo(202);
  }

  private void keepWithVideo(final String songId) throws Exception {
    keep();
    store.save(new Show(ID, "Kept", songId, 28.0, 3, false, NOW));
    Files.write(dir.resolve(ID).resolve("video.mp4"), new byte[] {4});
    when(jobs.get(ID))
        .thenReturn(
            Optional.of(new ShowJobs.Job(ID, ShowJobs.Stage.DONE, "Kept", 3, 3, null, NOW)));
    when(jobs.film(ID)).thenReturn(true);
    when(jobs.video(ID)).thenReturn(ShowJobs.Video.READY);
  }

  @Test
  void aReportedSlideshowIsHiddenFromEveryoneButTheOwner() throws Exception {
    keepWithVideo("");
    // Nobody reported it: it is shown without a mark.
    assertShown();
    assertThat(controller.shows().get(0)).doesNotContainKey("reported").hasSize(7);
    assertThat(controller.show(ID).getBody()).doesNotContainKey("reported");
    safety.report(ID, "");
    // Gone for everyone, its maker included.
    assertHidden();
    // The owner still sees it, marked.
    when(makers.admin()).thenReturn(true);
    assertShown();
    assertThat(controller.shows().get(0)).containsEntry("reported", true).hasSize(8);
    assertThat(controller.show(ID).getBody()).containsEntry("reported", true);
  }

  @Test
  void aSlideshowThatPlaysAReportedSongIsHiddenWithIt() throws Exception {
    keepWithVideo(SONG);
    assertShown();
    safety.report(SONG, "");
    assertHidden();
    // The owner sees it without a mark: it was the song that was reported.
    when(makers.admin()).thenReturn(true);
    assertShown();
    assertThat(controller.shows().get(0)).doesNotContainKey("reported");
    assertThat(controller.show(ID).getBody()).doesNotContainKey("reported");
  }

  @Test
  void aReportedIdIsHiddenEvenWhileNoSlideshowIsKeptUnderIt() throws Exception {
    when(jobs.get("j1"))
        .thenReturn(
            Optional.of(new ShowJobs.Job("j1", ShowJobs.Stage.PICTURES, "T", 1, 4, null, null)));
    assertThat(controller.show("j1").getStatusCode().value()).isEqualTo(200);
    safety.report("j1", "");
    assertThat(controller.show("j1").getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void deletingAReportedSlideshowForgetsItsReport() throws Exception {
    keep();
    safety.report(ID, "");
    // Its maker may still take it away.
    assertThat(controller.delete(ID).getStatusCode().value()).isEqualTo(204);
    assertThat(store.find(ID)).isEmpty();
    assertThat(safety.hidden(ID)).isFalse();
    assertThat(safety.reports()).isEmpty();
  }

  // -- Making a kept slideshow again
  // ---------------------------------------------------------------

  private static final String SONG_ID = "99999999-2222-3333-4444-555555555555";

  @Test
  void aSlideshowMadeAgainPlaysTheFirstOnesRecordingAndKeepsItsTitleAndSource() throws Exception {
    keep();
    store.keep(ID, new ShowAnswers("T", "", "memo.m4a", "blond hair", 0, "heard", List.of("a")));
    final ResponseEntity<Map<String, String>> res =
        controller.create("", "", null, "", " red hair ", null, " " + ID + " ");
    assertThat(res.getStatusCode().value()).isEqualTo(202);
    final ShowJobs.Request request = submitted();
    // The title of the first, since none was asked for (it is no file name to cut an ending off).
    assertThat(request.title()).isEqualTo("Dana's \"Day\": 1/2");
    assertThat(request.songId()).isEmpty();
    assertThat(request.about()).isEqualTo("red hair");
    assertThat(request.source()).isEqualTo("memo.m4a");
    assertThat(request.photos()).isEmpty();
    // A copy of its recording, among the uploads: the job discards what it is given.
    assertThat(request.audio().getParent()).isEqualTo(dir.resolve("tmp"));
    assertThat(Files.readAllBytes(request.audio())).containsExactly(1);
    assertThat(store.file(ID, "audio.mp3")).isPresent();
    verify(makers).claim("id-1");
  }

  @Test
  void aSlideshowMadeAgainTakesANewTitleAndPhotosAndItsSongWhileThatIsKept() throws Exception {
    final Path folder = store.create(ID);
    Files.write(folder.resolve("audio.mp3"), new byte[] {5});
    store.save(new Show(ID, "First", SONG_ID, 28.0, 3, true, NOW));
    controller.create(" Second ", "", null, "", "", List.of(file("a.jpg", 3)), ID);
    final ShowJobs.Request request = submitted();
    assertThat(request.title()).isEqualTo("Second");
    // The song it plays, for its lyrics and cover; the recording too, in case the song is gone.
    assertThat(request.songId()).isEqualTo(SONG_ID);
    assertThat(Files.readAllBytes(request.audio())).containsExactly(5);
    assertThat(request.photos()).hasSize(1);
    // One made before answers were kept says nothing of where its recording came from.
    assertThat(request.source()).isEmpty();
  }

  @Test
  void aSongAskedForBesideASlideshowToMakeAgainIsNotTheOnePlayed() throws Exception {
    keep();
    controller.create("", SONG_ID, null, "", "", null, ID);
    assertThat(submitted().songId()).isEmpty();
  }

  @Test
  void onlyOnesOwnKeptSlideshowIsMadeAgain() throws Exception {
    keep();
    // None such, or not an id at all.
    assertThat(controller.create("", "", null, "", "", null, SONG_ID).getStatusCode().value())
        .isEqualTo(404);
    assertThat(controller.create("", "", null, "", "", null, "nope").getStatusCode().value())
        .isEqualTo(404);
    // Someone else's.
    when(makers.may(ID)).thenReturn(false);
    assertThat(controller.create("", "", null, "", "", null, ID).getStatusCode().value())
        .isEqualTo(403);
    // A reported one is gone for everyone but the owner.
    when(makers.may(ID)).thenReturn(true);
    safety.report(ID, "");
    assertThat(controller.create("", "", null, "", "", null, ID).getStatusCode().value())
        .isEqualTo(404);
    verify(jobs, never()).submit(any());
    assertThat(dir.resolve("tmp")).doesNotExist();
  }

  @Test
  void anUploadOrALinkWinsOverASlideshowToMakeAgain() throws Exception {
    keep();
    // Even someone else's, or none: it isn't looked at, and nobody is asked whose "none" is.
    when(makers.may(ID)).thenReturn(false);
    when(makers.may("")).thenReturn(false);
    controller.create("T", "", file("memo.m4a", 7), "", "", null, ID);
    final ShowJobs.Request request = submitted();
    assertThat(Files.readAllBytes(request.audio())).containsExactly(7);
    assertThat(request.source()).isEqualTo("memo.m4a");
    when(fetcher.fetch(any(), any()))
        .thenAnswer(
            call -> {
              Files.write(call.<Path>getArgument(1), new byte[] {8});
              return java.net.URI.create("https://example.com/s.mp3");
            });
    assertThat(
            controller
                .create("T", "", null, "https://example.com/s.mp3", "", null, "nope")
                .getStatusCode()
                .value())
        .isEqualTo(202);
  }

  @Test
  void whatASlideshowWasMadeWithIsForItsMakerAlone() throws Exception {
    keep();
    // One made before answers were kept: no description, and its pictures were photos.
    assertThat(controller.answers(ID).getBody())
        .containsExactly(Map.entry("about", ""), Map.entry("painted", false));
    store.keep(ID, new ShowAnswers("T", "", "memo.m4a", "blond hair", 0, "heard", List.of("a")));
    final ResponseEntity<Map<String, Object>> own = controller.answers(ID);
    assertThat(own.getStatusCode().value()).isEqualTo(200);
    // What was asked of the pictures, and nothing of what was heard or planned.
    assertThat(own.getBody())
        .containsExactly(Map.entry("about", "blond hair"), Map.entry("painted", false));
    final Path folder = store.create(SONG_ID);
    Files.write(folder.resolve("audio.mp3"), new byte[] {1});
    store.save(new Show(SONG_ID, "Painted", "", 28.0, 3, true, NOW));
    assertThat(controller.answers(SONG_ID).getBody()).containsEntry("painted", true);
    when(makers.may(ID)).thenReturn(false);
    assertThat(controller.answers(ID).getStatusCode().value()).isEqualTo(403);
    assertThat(controller.answers(ID).getBody()).isNull();
    assertThat(controller.answers("nope").getStatusCode().value()).isEqualTo(404);
    when(makers.may(ID)).thenReturn(true);
    safety.report(ID, "");
    assertThat(controller.answers(ID).getStatusCode().value()).isEqualTo(404);
  }
}
