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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.Retention;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * What is kept, and for how long. Music Maker is open to the outside for demonstrations: a song or
 * slideshow a visitor from outside made is safe for a day ({@link Keep#safeHours()}), then gives
 * way when room is needed for a new one, and goes after a week in any case. One given as a gift is
 * kept while its gift page is ({@link Keep#giftDays()} from the gift's making). What the home
 * network made is kept until someone deletes it.
 */
@Component
public class Shelf {

  private static final Logger log = LoggerFactory.getLogger(Shelf.class);

  private final SongStore songs;
  private final ShowStore shows;
  private final GiftStore gifts;
  private final SongJobs songJobs;
  private final ShowJobs showJobs;
  private final Makers makers;
  private final Keep keep;
  private final Clock clock;

  /**
   * Creates the shelf.
   *
   * @param songs the kept songs
   * @param shows the kept slideshows
   * @param gifts the gift pages
   * @param songJobs forgets a dropped song's job
   * @param showJobs forgets a dropped slideshow's job
   * @param makers knows which were made from outside
   * @param keep how long things are kept
   */
  @Autowired
  public Shelf(
      final SongStore songs,
      final ShowStore shows,
      final GiftStore gifts,
      final SongJobs songJobs,
      final ShowJobs showJobs,
      final Makers makers,
      final Keep keep) {
    this(songs, shows, gifts, songJobs, showJobs, makers, keep, Clock.systemUTC());
  }

  @SuppressWarnings("PMD.ExcessiveParameterList")
  Shelf(
      final SongStore songs,
      final ShowStore shows,
      final GiftStore gifts,
      final SongJobs songJobs,
      final ShowJobs showJobs,
      final Makers makers,
      final Keep keep,
      final Clock clock) {
    this.songs = songs;
    this.shows = shows;
    this.gifts = gifts;
    this.songJobs = songJobs;
    this.showJobs = showJobs;
    this.makers = makers;
    this.keep = keep;
    this.clock = clock;
  }

  /**
   * Which kept things give way so that one more can be started.
   *
   * @param spare what may give way, the first to go first
   * @param past what the maker gives up of their own anyway
   * @param held how many are kept or in the making once {@code past} are gone
   * @param most how many are kept
   * @return of {@code spare}, as many as it takes to leave room for one, or as many as there are
   */
  static List<String> room(
      final List<String> spare, final List<String> past, final int held, final int most) {
    final List<String> free = spare.stream().filter(id -> !past.contains(id)).toList();
    return free.subList(0, Math.clamp((long) held - most + 1, 0, free.size()));
  }

  /**
   * The songs that may give way to a new one.
   *
   * @return the ids of the outside songs past their guaranteed time and held by no gift, oldest
   *     first
   */
  public List<String> spareSongs() {
    return keep.retention().spare(songItems(), clock.instant());
  }

  /**
   * The slideshows that may give way to a new one.
   *
   * @return the ids of the outside slideshows past their guaranteed time and held by no gift,
   *     oldest first
   */
  public List<String> spareShows() {
    return keep.retention().spare(showItems(), clock.instant());
  }

  /**
   * Until when a gift page plays, if its song was made from outside.
   *
   * @param gift the gift
   * @return its last moment, or empty for a gift of a song the home network made
   */
  public Optional<Instant> until(final Gift gift) {
    return makers.outside(gift.songId())
        ? Optional.of(gift.created().plus(keep.gift()))
        : Optional.empty();
  }

  /**
   * Removes a kept song with everything that goes with it.
   *
   * @param id the song's id
   * @throws IOException if a file can't be deleted
   */
  public void dropSong(final String id) throws IOException {
    songs.remove(id);
    songJobs.forget(id);
    makers.forget(id);
  }

  /**
   * Removes a kept slideshow with everything that goes with it.
   *
   * @param id the slideshow's id
   */
  public void dropShow(final String id) {
    shows.remove(id);
    showJobs.forget(id);
    makers.forget(id);
  }

  /**
   * Every hour: the gift pages past their time go, then the outside songs and slideshows kept as
   * long as any is, and the MP4 of an outside slideshow past its guaranteed time (it is most of
   * what a slideshow takes on disk, and is made again when asked for).
   */
  @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT1H")
  public void sweep() {
    final Instant now = clock.instant();
    for (final Gift gift : gifts.list()) {
      if (until(gift).filter(end -> !now.isBefore(end)).isPresent()) {
        gifts.remove(gift.id());
        log.info("Shelf: gift {} is past its {} days", gift.id(), keep.giftDays());
      }
    }
    for (final String id : keep.retention().over(songItems(), now)) {
      try {
        dropSong(id);
        log.info("Shelf: song {} is past its {} days", id, keep.longestDays());
      } catch (IOException e) {
        log.warn("Shelf: can't drop song {} -- {}", id, e.toString());
      }
    }
    for (final String id : keep.retention().over(showItems(), now)) {
      dropShow(id);
      log.info("Shelf: slideshow {} is past its {} days", id, keep.longestDays());
    }
    for (final String id : keep.retention().spare(showItems(), now)) {
      final Optional<Path> video = shows.file(id, "video.mp4");
      if (video.isEmpty()) continue;
      try {
        Files.deleteIfExists(video.get());
        log.info("Shelf: dropped the MP4 of slideshow {}", id);
      } catch (IOException e) {
        log.warn("Shelf: can't drop the MP4 of {} -- {}", id, e.toString());
      }
    }
  }

  private List<Retention.Item> songItems() {
    final Map<String, Instant> held = held(Gift::songId);
    final List<Retention.Item> items = new ArrayList<>();
    for (final Song s : songs.list()) {
      items.add(new Retention.Item(s.id(), s.created(), makers.outside(s.id()), held.get(s.id())));
    }
    return items;
  }

  private List<Retention.Item> showItems() {
    final Map<String, Instant> held = held(Gift::showId);
    final List<Retention.Item> items = new ArrayList<>();
    for (final Show s : shows.list()) {
      items.add(new Retention.Item(s.id(), s.created(), makers.outside(s.id()), held.get(s.id())));
    }
    return items;
  }

  /** Until when each gifted song, or slideshow, is held by its newest gift. */
  private Map<String, Instant> held(final Function<Gift, String> what) {
    final Map<String, Instant> held = new HashMap<>();
    for (final Gift gift : gifts.list()) {
      held.merge(
          what.apply(gift), gift.created().plus(keep.gift()), (a, b) -> a.isAfter(b) ? a : b);
    }
    return held;
  }
}
