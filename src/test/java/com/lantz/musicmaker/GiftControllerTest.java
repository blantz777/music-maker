package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;

class GiftControllerTest {

  private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
  private static final String SONG = "0f8fad5b-d9cb-469f-a165-70867728950e";
  private static final String SHOW = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
  private static final String GIFT = "3f2504e0-4f89-41d3-9a0c-0305e82c3301";

  private final GiftStore gifts = mock(GiftStore.class);
  private final SongStore songs = mock(SongStore.class);
  private final ShowStore shows = mock(ShowStore.class);
  private final com.lantz.appcommons.Makers makers = mock(com.lantz.appcommons.Makers.class);
  private final GiftController controller =
      new GiftController(
          gifts,
          songs,
          shows,
          Songs.open(makers),
          Songs.shelf(gifts, songs, shows, makers),
          " ",
          Clock.fixed(NOW, ZoneOffset.UTC));

  @BeforeEach
  void setUp() {
    when(songs.find(any())).thenReturn(Optional.empty());
    when(shows.find(any())).thenReturn(Optional.empty());
    when(songs.find(SONG))
        .thenReturn(Optional.of(new Song(SONG, "Dana's Day", "la", "pop", Songs.dana(), NOW)));
    when(shows.find(SHOW))
        .thenReturn(Optional.of(new Show(SHOW, "Dana's Day", SONG, 60, 4, true, NOW)));
  }

  private Gift saved() throws Exception {
    final ArgumentCaptor<Gift> gift = ArgumentCaptor.forClass(Gift.class);
    verify(gifts).save(gift.capture());
    return gift.getValue();
  }

  @Test
  void aSongIsGivenWithItsSlideshowANameAndANote() throws Exception {
    final ResponseEntity<Map<String, String>> res =
        controller.create(
            new GiftController.Request(
                " " + SONG, SHOW, " Your brother ", "  Happy birthday!\nLove you\u0007 "));
    assertThat(res.getStatusCode().value()).isEqualTo(201);
    final Gift gift = saved();
    assertThat(res.getBody()).containsExactly(Map.entry("id", gift.id()));
    assertThat(gift.id()).hasSize(36);
    assertThat(gift)
        .isEqualTo(
            new Gift(gift.id(), SONG, SHOW, "Your brother", "Happy birthday!\nLove you", NOW));
  }

  @Test
  void withAPublicAddressTheLinkStartsThere() throws Exception {
    final GiftController open =
        new GiftController(
            gifts,
            songs,
            shows,
            Songs.open(makers),
            Songs.shelf(gifts, songs, shows, makers),
            " https://example.com/music/ ",
            Clock.fixed(NOW, ZoneOffset.UTC));
    final Map<String, String> made =
        open.create(new GiftController.Request(SONG, null, null, null)).getBody();
    assertThat(made)
        .containsExactly(
            Map.entry("id", saved().id()),
            Map.entry("link", "https://example.com/music/?gift=" + saved().id()));
  }

  @Test
  void theSongAloneIsGivenFromWhoeverItWasMadeBy() throws Exception {
    controller.create(new GiftController.Request(SONG, null, null, null));
    assertThat(saved()).isEqualTo(new Gift(saved().id(), SONG, "", "Brian", "", NOW));
  }

  @Test
  void aLongNoteIsCut() throws Exception {
    controller.create(
        new GiftController.Request(SONG, "", "", "n".repeat(GiftController.NOTE_MAX + 1)));
    assertThat(saved().note()).hasSize(GiftController.NOTE_MAX);
  }

  @Test
  void aMissingSongOrAnotherSongsSlideshowIsRefused() throws Exception {
    final ResponseEntity<Map<String, String>> gone =
        controller.create(new GiftController.Request(null, null, null, null));
    assertThat(gone.getStatusCode().value()).isEqualTo(400);
    assertThat(gone.getBody()).containsEntry("error", "That song is gone. Please make it again.");
    when(shows.find(SHOW))
        .thenReturn(Optional.of(new Show(SHOW, "Other", "another-song", 60, 4, true, NOW)));
    final ResponseEntity<Map<String, String>> other =
        controller.create(new GiftController.Request(SONG, SHOW, null, null));
    assertThat(other.getStatusCode().value()).isEqualTo(400);
    assertThat(other.getBody()).containsEntry("error", "That slideshow isn't one of this song's.");
    assertThat(
            controller
                .create(new GiftController.Request(SONG, GIFT, null, null))
                .getStatusCode()
                .value())
        .isEqualTo(400);
    verify(gifts, never()).save(any());
  }

  @Test
  void theGiftPageGetsWhoItIsForAndFromAndWhatToPlay() {
    when(gifts.find(GIFT))
        .thenReturn(Optional.of(new Gift(GIFT, SONG, SHOW, "Your brother", "Hi", NOW)));
    final ResponseEntity<Map<String, String>> res = controller.gift(GIFT);
    assertThat(res.getStatusCode().value()).isEqualTo(200);
    assertThat(res.getBody())
        .containsExactly(
            Map.entry("id", GIFT),
            Map.entry("to", "Dana"),
            Map.entry("from", "Your brother"),
            Map.entry("note", "Hi"),
            Map.entry("title", "Dana's Day"),
            Map.entry("songId", SONG),
            Map.entry("showId", SHOW));
    // A slideshow that is no longer kept leaves the song alone.
    when(shows.find(SHOW)).thenReturn(Optional.empty());
    assertThat(controller.gift(GIFT).getBody()).containsEntry("showId", "");
  }

  @Test
  void anUnknownGiftOrOneWhoseSongIsGoneIs404() {
    when(gifts.find(GIFT)).thenReturn(Optional.empty());
    assertThat(controller.gift(GIFT).getStatusCode().value()).isEqualTo(404);
    when(gifts.find(GIFT)).thenReturn(Optional.of(new Gift(GIFT, "gone", "", "B", "", NOW)));
    assertThat(controller.gift(GIFT).getStatusCode().value()).isEqualTo(404);
  }

  @Test
  @SuppressWarnings("unchecked")
  void makingAGiftDropsTheOnesThatNoLongerPlayAndTheOldestPastTheLimit() throws Exception {
    controller.create(new GiftController.Request(SONG, null, null, null));
    final org.mockito.ArgumentCaptor<java.util.function.Predicate<Gift>> plays =
        org.mockito.ArgumentCaptor.forClass(java.util.function.Predicate.class);
    final org.mockito.InOrder order = org.mockito.Mockito.inOrder(gifts);
    order.verify(gifts).save(org.mockito.ArgumentMatchers.any());
    order.verify(gifts).prune(plays.capture(), org.mockito.ArgumentMatchers.eq(1000));
    assertThat(plays.getValue().test(new Gift(GIFT, SONG, "", "", "", NOW))).isTrue();
    assertThat(plays.getValue().test(new Gift(GIFT, SHOW, "", "", "", NOW))).isFalse();
  }

  @Test
  void aGiftOfAnOutsideSongSaysUntilWhenItPlays() throws Exception {
    when(makers.outside(SONG)).thenReturn(true);
    final Map<String, String> made =
        controller.create(new GiftController.Request(SONG, null, null, null)).getBody();
    assertThat(made).containsEntry("until", NOW.plus(java.time.Duration.ofDays(30)).toString());
    when(gifts.find(GIFT)).thenReturn(Optional.of(new Gift(GIFT, SONG, "", "B", "", NOW)));
    assertThat(controller.gift(GIFT).getBody())
        .containsEntry("until", NOW.plus(java.time.Duration.ofDays(30)).toString());
    // A gift of a song made at home stays.
    when(makers.outside(SONG)).thenReturn(false);
    assertThat(controller.gift(GIFT).getBody()).doesNotContainKey("until");
    assertThat(controller.create(new GiftController.Request(SONG, null, null, null)).getBody())
        .doesNotContainKey("until");
  }
}
