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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import net.blantz.appcommons.Makers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShelfTest {

  private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

  private final SongStore songs = mock(SongStore.class);
  private final ShowStore shows = mock(ShowStore.class);
  private final GiftStore gifts = mock(GiftStore.class);
  private final SongJobs songJobs = mock(SongJobs.class);
  private final ShowJobs showJobs = mock(ShowJobs.class);
  private final Makers makers = mock(Makers.class);
  private final Shelf shelf =
      new Shelf(
          songs,
          shows,
          gifts,
          songJobs,
          showJobs,
          makers,
          new Keep(24, 7, 30),
          Clock.fixed(NOW, ZoneOffset.UTC));

  private static Song song(final String id, final long hoursOld) {
    return new Song(id, "T", "L", "s", Songs.dana(), NOW.minus(Duration.ofHours(hoursOld)));
  }

  private static Show show(final String id, final long hoursOld) {
    return new Show(id, "T", "", 28.0, 3, false, NOW.minus(Duration.ofHours(hoursOld)));
  }

  private static Gift gift(final String id, final String song, final String show, final long days) {
    return new Gift(id, song, show, "From", "", NOW.minus(Duration.ofDays(days)));
  }

  @Test
  void theSettingsAreARule() {
    final Keep keep = new Keep(24, 7, 30);
    assertThat(keep.retention().safe()).isEqualTo(Duration.ofHours(24));
    assertThat(keep.retention().longest()).isEqualTo(Duration.ofDays(7));
    assertThat(keep.gift()).isEqualTo(Duration.ofDays(30));
  }

  @Test
  void asManyGiveWayAsItTakesToLeaveRoomForOne() {
    final List<String> spare = List.of("a", "b", "c");
    // Room already.
    assertThat(Shelf.room(spare, List.of(), 8, 10)).isEmpty();
    assertThat(Shelf.room(spare, List.of(), 9, 10)).isEmpty();
    // Full, and two over.
    assertThat(Shelf.room(spare, List.of(), 10, 10)).containsExactly("a");
    assertThat(Shelf.room(spare, List.of(), 11, 10)).containsExactly("a", "b");
    // Never more than there are, and never one the maker gives up anyway.
    assertThat(Shelf.room(spare, List.of(), 20, 10)).containsExactly("a", "b", "c");
    assertThat(Shelf.room(spare, List.of("a"), 10, 10)).containsExactly("b");
    assertThat(Shelf.room(List.of(), List.of(), 10, 10)).isEmpty();
  }

  @Test
  void anOutsideSongPastItsDayIsSpareUnlessAGiftStillHoldsIt() {
    when(songs.list())
        .thenReturn(List.of(song("new", 2), song("day", 30), song("gifted", 40), song("home", 90)));
    for (final String id : List.of("new", "day", "gifted"))
      when(makers.outside(id)).thenReturn(true);
    // The newest gift of a song is the one that counts.
    when(gifts.list())
        .thenReturn(List.of(gift("g1", "gifted", "", 40), gift("g2", "gifted", "", 1)));
    assertThat(shelf.spareSongs()).containsExactly("day");
    when(gifts.list())
        .thenReturn(List.of(gift("g2", "gifted", "", 30), gift("g1", "gifted", "", 40)));
    assertThat(shelf.spareSongs()).containsExactly("gifted", "day");
    // Whichever order the gifts are read in.
    when(gifts.list())
        .thenReturn(List.of(gift("g2", "gifted", "", 1), gift("g1", "gifted", "", 40)));
    assertThat(shelf.spareSongs()).containsExactly("day");
  }

  @Test
  void aSlideshowIsHeldOnlyByAGiftThatPlaysIt() {
    when(shows.list()).thenReturn(List.of(show("a", 30), show("b", 40)));
    when(makers.outside("a")).thenReturn(true);
    when(makers.outside("b")).thenReturn(true);
    when(gifts.list()).thenReturn(List.of(gift("g1", "song", "b", 2), gift("g2", "song", "", 2)));
    assertThat(shelf.spareShows()).containsExactly("a");
  }

  @Test
  void aGiftOfAnOutsideSongPlaysThirtyDaysAndOneOfAHomeSongStays() {
    final Gift gift = gift("g", "song", "", 3);
    assertThat(shelf.until(gift)).isEmpty();
    when(makers.outside("song")).thenReturn(true);
    assertThat(shelf.until(gift)).contains(NOW.plus(Duration.ofDays(27)));
  }

  @Test
  void droppingTakesTheJobAndTheMakerAlong() throws Exception {
    shelf.dropSong("s");
    verify(songs).remove("s");
    verify(songJobs).forget("s");
    verify(makers).forget("s");
    shelf.dropShow("w");
    verify(shows).remove("w");
    verify(showJobs).forget("w");
    verify(makers).forget("w");
  }

  @Test
  void theSweepDropsWhatIsPastItsTime(@TempDir final Path dir) throws Exception {
    when(songs.list())
        .thenReturn(
            List.of(
                song("s-day", 30), song("s-week", 170), song("s-home", 900), song("s-stuck", 200)));
    when(shows.list())
        .thenReturn(List.of(show("w-new", 3), show("w-day", 30), show("w-week", 170)));
    for (final String id :
        List.of("s-day", "s-week", "s-stuck", "w-new", "w-day", "w-week", "gone")) {
      when(makers.outside(id)).thenReturn(true);
    }
    doThrow(new IOException("busy")).when(songs).remove("s-stuck");
    // An outside song's gift past its 30 days goes; one in time, and one of a home song, stay.
    when(gifts.list())
        .thenReturn(
            List.of(
                gift("g-old", "gone", "", 30),
                gift("g-new", "gone", "", 29),
                gift("g-home", "s-home", "", 99)));
    final Path video = Files.write(dir.resolve("video.mp4"), new byte[] {4});
    final Path young = Files.write(dir.resolve("young.mp4"), new byte[] {4});
    when(shows.file("w-day", "video.mp4")).thenReturn(Optional.of(video));
    when(shows.file("w-new", "video.mp4")).thenReturn(Optional.of(young));
    when(shows.file("w-week", "video.mp4")).thenReturn(Optional.empty());

    shelf.sweep();

    verify(gifts).remove("g-old");
    verify(gifts, never()).remove("g-new");
    verify(gifts, never()).remove("g-home");
    verify(songs).remove("s-week");
    verify(songs, never()).remove("s-day");
    verify(songs, never()).remove("s-home");
    // One that couldn't be dropped stops nothing else.
    verify(songs).remove("s-stuck");
    verify(shows).remove("w-week");
    verify(shows, never()).remove("w-day");
    // The MP4 of an outside slideshow past its day goes; the slideshow stays.
    assertThat(video).doesNotExist();
    assertThat(young).exists();
  }

  @Test
  void anMp4ThatCantBeDroppedIsLeft(@TempDir final Path dir) throws Exception {
    when(shows.list()).thenReturn(List.of(show("w-day", 30)));
    when(makers.outside("w-day")).thenReturn(true);
    // A folder with something in it can't be deleted as a file.
    final Path stuck = Files.createDirectories(dir.resolve("video.mp4"));
    Files.write(stuck.resolve("inside"), new byte[1]);
    when(shows.file("w-day", "video.mp4")).thenReturn(Optional.of(stuck));
    shelf.sweep();
    assertThat(stuck).exists();
  }

  @Test
  void theShelfSpringMakesReadsTheRealClock() {
    final Shelf real =
        new Shelf(songs, shows, gifts, songJobs, showJobs, makers, new Keep(24, 7, 30));
    when(songs.list())
        .thenReturn(List.of(new Song("old", "T", "L", "s", Songs.dana(), Instant.EPOCH)));
    when(makers.outside("old")).thenReturn(true);
    assertThat(real.spareSongs()).containsExactly("old");
  }
}
