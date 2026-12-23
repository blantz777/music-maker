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

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.Makers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class ReportControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
  private static final String SONG = "0f8fad5b-d9cb-469f-a165-70867728950e";
  private static final String SHOW = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
  private static final String GIFT = "3f2504e0-4f89-41d3-9a0c-0305e82c3301";

  private final SongStore songs = mock(SongStore.class);
  private final ShowStore shows = mock(ShowStore.class);
  private final GiftStore gifts = mock(GiftStore.class);
  private final Makers makers = mock(Makers.class);
  private final Safety safety = Songs.safety(makers);
  private final ReportController controller =
      new ReportController(safety, makers, songs, shows, gifts);

  @BeforeEach
  void setUp() {
    when(songs.find(SONG))
        .thenReturn(Optional.of(new Song(SONG, "Dana's Day", "la", "pop", Songs.dana(), NOW)));
    when(shows.find(SHOW))
        .thenReturn(Optional.of(new Show(SHOW, "Road trip", SONG, 60, 4, true, NOW)));
    when(gifts.find(GIFT)).thenReturn(Optional.of(new Gift(GIFT, SONG, "", "Brian", "Hi", NOW)));
  }

  private int report(final String kind, final String id) throws Exception {
    return controller.report(kind, id, null).getStatusCode().value();
  }

  @Test
  void anyoneReportsASongASlideshowOrAGiftPageAndItIsHiddenAtOnce() throws Exception {
    final ResponseEntity<Map<String, String>> done =
        controller.report("songs", SONG, new ReportController.Complaint(" that is \n me "));
    assertThat(done.getStatusCode().value()).isEqualTo(204);
    assertThat(done.getBody()).isNull();
    assertThat(safety.hidden(SONG)).isTrue();
    assertThat(safety.reports())
        .extracting("id", "address", "reason", "when")
        .containsExactly(
            org.assertj.core.api.Assertions.tuple(SONG, Songs.FROM, "that is me", Songs.SHELF_NOW));
    assertThat(report("shows", SHOW)).isEqualTo(204);
    assertThat(safety.hidden(SHOW)).isTrue();
    assertThat(safety.hidden(GIFT)).isFalse();
  }

  @Test
  void aGiftPageIsReportedLikeAnythingElse() throws Exception {
    assertThat(report("gifts", GIFT)).isEqualTo(204);
    assertThat(safety.hidden(GIFT)).isTrue();
    assertThat(safety.hidden(SONG)).isFalse();
  }

  @Test
  void whatIsNotThereOrIsHiddenAlreadyIsNotFound() throws Exception {
    assertThat(report("songs", "nope")).isEqualTo(404);
    // An id is only looked for among its own kind.
    assertThat(report("songs", SHOW)).isEqualTo(404);
    assertThat(report("songs", GIFT)).isEqualTo(404);
    assertThat(report("shows", SONG)).isEqualTo(404);
    assertThat(report("shows", GIFT)).isEqualTo(404);
    assertThat(report("gifts", SONG)).isEqualTo(404);
    assertThat(report("gifts", SHOW)).isEqualTo(404);
    assertThat(safety.reports()).isEmpty();
    assertThat(report("songs", SONG)).isEqualTo(204);
    assertThat(report("songs", SONG)).isEqualTo(404);
    // None of those 404s was counted against the address: one more report is still taken.
    assertThat(report("shows", SHOW)).isEqualTo(204);
  }

  @Test
  void aReportNeedsNoReasonAndOneAddressReportsOnlySoMany() throws Exception {
    assertThat(report("songs", SONG)).isEqualTo(204);
    assertThat(
            controller
                .report("shows", SHOW, new ReportController.Complaint(null))
                .getStatusCode()
                .value())
        .isEqualTo(204);
    assertThat(safety.reports()).extracting("reason").containsOnly("");
    final ResponseEntity<Map<String, String>> tooMany = controller.report("gifts", GIFT, null);
    assertThat(tooMany.getStatusCode().value()).isEqualTo(429);
    assertThat(tooMany.getBody())
        .isEqualTo(
            Map.of("error", "That's a lot of reports from one place. Please try again later."));
    assertThat(safety.hidden(GIFT)).isFalse();
    // The owner is held to no limit, and a long reason is cut.
    when(makers.admin()).thenReturn(true);
    controller.report("gifts", GIFT, new ReportController.Complaint("r".repeat(400)));
    assertThat(safety.reports().stream().filter(r -> r.id().equals(GIFT)).findFirst())
        .get()
        .extracting("reason")
        .isEqualTo("r".repeat(300));
  }

  @Test
  void onlyTheOwnerSeesTheReportsAndPutsThingsBack() throws Exception {
    when(makers.keyOf(SONG)).thenReturn("hash");
    safety.record(SONG, "song");
    controller.report("songs", SONG, new ReportController.Complaint("mine"));
    controller.report("gifts", GIFT, null);
    assertThat(controller.reports().getStatusCode().value()).isEqualTo(403);
    assertThat(controller.reports().getBody()).isNull();
    assertThat(controller.restore(SONG).getStatusCode().value()).isEqualTo(403);
    assertThat(safety.hidden(SONG)).isTrue();

    when(makers.admin()).thenReturn(true);
    final ResponseEntity<List<Map<String, Object>>> listed = controller.reports();
    assertThat(listed.getStatusCode().value()).isEqualTo(200);
    final Map<String, Object> song = new LinkedHashMap<>();
    song.put("id", SONG);
    song.put("reported", Songs.SHELF_NOW.toString());
    song.put("from", Songs.FROM);
    song.put("reason", "mine");
    song.put("kind", "song");
    song.put("title", "Dana's Day");
    song.put("madeFrom", Songs.FROM);
    song.put("madeAt", Songs.SHELF_NOW.toString());
    song.put("maker", "hash");
    // A gift page is named after its song; nobody recorded this one.
    final Map<String, Object> gift = new LinkedHashMap<>();
    gift.put("id", GIFT);
    gift.put("reported", Songs.SHELF_NOW.toString());
    gift.put("from", Songs.FROM);
    gift.put("reason", "");
    gift.put("kind", "gift");
    gift.put("title", "Dana's Day");
    assertThat(listed.getBody()).containsExactlyInAnyOrder(song, gift);
    assertThat(listed.getBody().get(0).keySet()).first().isEqualTo("id");

    assertThat(controller.restore(SONG).getStatusCode().value()).isEqualTo(204);
    assertThat(safety.hidden(SONG)).isFalse();
    assertThat(safety.hidden(GIFT)).isTrue();
    assertThat(controller.restore(SONG).getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void aReportedSlideshowIsListedByItsOwnTitle() throws Exception {
    when(makers.keyOf(SHOW)).thenReturn("show-maker");
    safety.record(SHOW, "slideshow");
    controller.report("shows", SHOW, null);
    when(makers.admin()).thenReturn(true);
    assertThat(controller.reports().getBody().get(0))
        .containsEntry("kind", "slideshow")
        .containsEntry("title", "Road trip")
        .containsEntry("maker", "show-maker");
  }

  @Test
  void whatIsStillKeptIsListedAsWhatItIsWhateverItsRecordSays() throws Exception {
    safety.record(SONG, "an older name for it");
    controller.report("songs", SONG, null);
    when(makers.admin()).thenReturn(true);
    assertThat(controller.reports().getBody().get(0)).containsEntry("kind", "song");
  }

  @Test
  void aReportOfSomethingDeletedSinceIsStillListedByWhatItsRecordSays() throws Exception {
    safety.record(SHOW, "slideshow");
    controller.report("shows", SHOW, null);
    controller.report("gifts", GIFT, null);
    when(shows.find(SHOW)).thenReturn(Optional.empty());
    when(gifts.find(GIFT)).thenReturn(Optional.empty());
    when(makers.admin()).thenReturn(true);
    final List<Map<String, Object>> listed = controller.reports().getBody();
    final Map<String, Object> show =
        listed.stream().filter(v -> v.get("id").equals(SHOW)).findFirst().orElseThrow();
    assertThat(show).containsEntry("kind", "slideshow").containsEntry("title", "");
    assertThat(show).containsKeys("madeFrom", "madeAt", "maker");
    // Without a record nothing says what it was.
    final Map<String, Object> gift =
        listed.stream().filter(v -> v.get("id").equals(GIFT)).findFirst().orElseThrow();
    assertThat(gift).containsEntry("kind", "").containsEntry("title", "");
    assertThat(gift).doesNotContainKeys("madeFrom", "madeAt", "maker");
  }

  @Test
  void aGiftPageWhoseSongIsGoneHasNoTitle() throws Exception {
    controller.report("gifts", GIFT, null);
    when(songs.find(SONG)).thenReturn(Optional.empty());
    when(makers.admin()).thenReturn(true);
    assertThat(controller.reports().getBody().get(0))
        .containsEntry("kind", "gift")
        .containsEntry("title", "");
  }
}
