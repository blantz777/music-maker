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
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gift pages: a song, alone or with one of its slideshows, behind a link for the person it is for.
 * The page ({@code /?gift=<id>}) shows who it is for and from and the giver's note, then plays it.
 */
@RestController
@RequestMapping("/api/gifts")
public class GiftController {

  /** Longest note kept. */
  static final int NOTE_MAX = 600;

  private final GiftStore gifts;
  private final SongStore songs;
  private final ShowStore shows;
  private final FairShare gate;
  private final Shelf shelf;
  private final Safety safety;
  private final String publicUrl;
  private final Clock clock;

  /**
   * Creates the controller.
   *
   * @param gifts keeps the gift pages
   * @param songs the songs given
   * @param shows their slideshows
   * @param gate says how many gift pages are kept
   * @param shelf says until when a gift plays
   * @param safety checks a visitor's words, and knows what was reported
   * @param publicUrl where Music Maker is reached from outside the home network ({@code
   *     music-maker.public-url}), which gift links then start with; blank for none
   */
  @Autowired
  public GiftController(
      final GiftStore gifts,
      final SongStore songs,
      final ShowStore shows,
      final FairShare gate,
      final Shelf shelf,
      final Safety safety,
      @Value("${music-maker.public-url:}") final String publicUrl) {
    this(gifts, songs, shows, gate, shelf, safety, publicUrl, Clock.systemUTC());
  }

  GiftController(
      final GiftStore gifts,
      final SongStore songs,
      final ShowStore shows,
      final FairShare gate,
      final Shelf shelf,
      final Safety safety,
      final String publicUrl,
      final Clock clock) {
    this.safety = safety;
    this.gate = gate;
    this.shelf = shelf;
    this.gifts = gifts;
    this.songs = songs;
    this.shows = shows;
    this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
    this.clock = clock;
  }

  /**
   * What the page sends to make a gift page.
   *
   * @param songId the song to give
   * @param showId one of the song's slideshows to play with it; empty or missing for the song alone
   * @param from who it is from; empty or missing uses the name the song was made with
   * @param note words for the person it is for; optional
   */
  public record Request(
      @Nullable String songId,
      @Nullable String showId,
      @Nullable String from,
      @Nullable String note) {}

  /**
   * Makes a gift page.
   *
   * @param request the song, and optionally a slideshow, a name and a note
   * @return 201 {@code {"id"}}; 400 {@code {"error"}} when the song or slideshow can't be given, or
   *     a visitor's name or note can't be used
   * @throws IOException if the gift can't be kept
   */
  @PostMapping
  public ResponseEntity<Map<String, String>> create(@RequestBody final Request request)
      throws IOException {
    // A reported song or slideshow is given by nobody but the owner.
    final Optional<Song> song =
        songs.find(clean(request.songId(), SongRequest.NAME_MAX)).filter(s -> safety.shown(s.id()));
    if (song.isEmpty()) return problem("That song is gone. Please make it again.");
    final String showId = clean(request.showId(), SongRequest.NAME_MAX);
    if (!showId.isEmpty()
        && shows
            .find(showId)
            .filter(s -> s.songId().equals(song.get().id()) && safety.shown(s.id()))
            .isEmpty()) {
      return problem("That slideshow isn't one of this song's.");
    }
    final String from = clean(request.from(), SongRequest.NAME_MAX);
    final String note = clean(request.note(), NOTE_MAX);
    // What a visitor from outside typed is read before the page is made (cluster-build#51).
    final String unfit = safety.words(from, note);
    if (unfit != null) return problem(unfit);
    final Gift gift =
        new Gift(
            UUID.randomUUID().toString(),
            song.get().id(),
            showId,
            from.isEmpty() ? song.get().request().from() : from,
            note,
            clock.instant());
    gifts.save(gift);
    // Who asked for it, kept for the owner alone.
    safety.record(gift.id(), "gift");
    // A gift is a small file anyone may make: the ones whose song is gone go, and the oldest
    // past the limit.
    gifts.prune(g -> songs.find(g.songId()).isPresent(), gate.gifts());
    // With a public address the link opens for anyone, wherever the gift was made; without one
    // the page makes the link from its own address.
    final Map<String, String> made = new LinkedHashMap<>();
    made.put("id", gift.id());
    if (!publicUrl.isEmpty()) made.put("link", publicUrl + "/?gift=" + gift.id());
    shelf.until(gift).ifPresent(end -> made.put("until", end.toString()));
    return ResponseEntity.status(HttpStatus.CREATED).body(made);
  }

  /**
   * What a gift page shows.
   *
   * @param id the gift's id
   * @return who it is for and from, the note, the song's title and id, and the slideshow's id
   *     (empty when there is none, or it is no longer kept); 404 if the gift or its song is gone,
   *     or the gift, its song or its slideshow is reported. The owner sees a reported gift, marked
   *     {@code reported}
   */
  @GetMapping("/{id}")
  public ResponseEntity<Map<String, String>> gift(@PathVariable final String id) {
    final Optional<Gift> gift =
        gifts
            .find(id)
            .filter(g -> safety.shown(id) && safety.shown(g.songId()) && safety.shown(g.showId()));
    final Optional<Song> song = gift.flatMap(g -> songs.find(g.songId()));
    if (song.isEmpty()) return ResponseEntity.notFound().build();
    final Map<String, String> view = new LinkedHashMap<>();
    view.put("id", id);
    view.put("to", song.get().request().to());
    // An instrumental is for nobody by name, and has no lyrics for the page to draw.
    if (song.get().request().instrumental()) view.put("instrumental", "true");
    view.put("from", gift.get().from());
    view.put("note", gift.get().note());
    view.put("title", song.get().title());
    view.put("songId", song.get().id());
    view.put("showId", shows.find(gift.get().showId()).map(Show::id).orElse(""));
    shelf.until(gift.get()).ifPresent(end -> view.put("until", end.toString()));
    // Only the owner is ever shown a reported gift.
    if (safety.hidden(id)) view.put("reported", "true");
    return ResponseEntity.ok(view);
  }

  private static ResponseEntity<Map<String, String>> problem(final String sentence) {
    return ResponseEntity.badRequest().body(Map.of("error", sentence));
  }

  /** Trimmed, line breaks kept, at most {@code max} long. */
  private static String clean(final @Nullable String value, final int max) {
    if (value == null) return "";
    final String text = value.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").strip();
    return text.substring(0, Math.min(text.length(), max)).strip();
  }
}
