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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.Reports;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reporting a song, slideshow or gift page (cluster-build#51): "this is about me", "this shouldn't
 * be here". Anyone may, with no reason asked; it is hidden at once from everyone but the owner, who
 * either deletes it or puts it back.
 */
@RestController
@RequestMapping("/api")
public class ReportController {

  /** Said when one address has reported its share. */
  static final String TOO_MANY = "That's a lot of reports from one place. Please try again later.";

  private static final String SONGS = "songs";
  private static final String SHOWS = "shows";

  private final Safety safety;
  private final Makers makers;
  private final SongStore songs;
  private final ShowStore shows;
  private final GiftStore gifts;

  /**
   * Creates the controller.
   *
   * @param safety keeps the reports
   * @param makers knows whether the owner is asking
   * @param songs the kept songs
   * @param shows the kept slideshows
   * @param gifts the gift pages
   */
  public ReportController(
      final Safety safety,
      final Makers makers,
      final SongStore songs,
      final ShowStore shows,
      final GiftStore gifts) {
    this.safety = safety;
    this.makers = makers;
    this.songs = songs;
    this.shows = shows;
    this.gifts = gifts;
  }

  /**
   * What a report may say.
   *
   * @param reason why; may be missing
   */
  public record Complaint(@Nullable String reason) {}

  /**
   * Reports a song, slideshow or gift page.
   *
   * @param kind {@code songs}, {@code shows} or {@code gifts}
   * @param id its id
   * @param complaint the reason, if one was given
   * @return 204; 404 for one that isn't there, or is hidden already; 429 {@code {"error"}} for too
   *     many reports from one address
   * @throws IOException if the report can't be kept
   */
  @PostMapping("/{kind:songs|shows|gifts}/{id}/report")
  public ResponseEntity<Map<String, String>> report(
      @PathVariable final String kind,
      @PathVariable final String id,
      @RequestBody(required = false) final @Nullable Complaint complaint)
      throws IOException {
    if (!kept(kind, id) || !safety.shown(id)) return ResponseEntity.notFound().build();
    if (!safety.mayReport()) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", TOO_MANY));
    }
    final String reason = complaint == null || complaint.reason() == null ? "" : complaint.reason();
    safety.report(id, ShowController.clean(reason, Reports.REASON_MAX));
    return ResponseEntity.noContent().build();
  }

  /**
   * Puts a reported song, slideshow or gift page back. The owner only.
   *
   * @param id its id
   * @return 204; 403 for anyone else; 404 when it wasn't reported
   * @throws IOException if the report can't be removed
   */
  @DeleteMapping("/{kind:songs|shows|gifts}/{id}/report")
  public ResponseEntity<Void> restore(@PathVariable final String id) throws IOException {
    if (!makers.admin()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    return safety.restore(id)
        ? ResponseEntity.noContent().build()
        : ResponseEntity.notFound().build();
  }

  /**
   * Everything reported, for the owner: each with what was said, where the report came from, what
   * it is, and who asked for it while that record is kept.
   *
   * @return the reports, newest first; 403 for anyone but the owner
   */
  @GetMapping("/reports")
  public ResponseEntity<List<Map<String, Object>>> reports() {
    if (!makers.admin()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    return ResponseEntity.ok(safety.reports().stream().map(this::view).toList());
  }

  private Map<String, Object> view(final Reports.Report report) {
    final String id = report.id();
    final Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", id);
    view.put("reported", report.when().toString());
    view.put("from", report.address());
    view.put("reason", report.reason());
    final Named named = named(id);
    view.put("kind", named.kind());
    view.put("title", named.title());
    safety
        .record(id)
        .ifPresent(
            e -> {
              // Something deleted since: its record still says what it was.
              if (named.kind().isEmpty()) view.put("kind", e.what());
              view.put("madeFrom", e.address());
              view.put("madeAt", e.when().toString());
              view.put("maker", e.maker());
            });
    return view;
  }

  /** What a reported creation is, and its title; both empty for one deleted since. */
  private record Named(String kind, String title) {}

  private Named named(final String id) {
    final Optional<Song> song = songs.find(id);
    if (song.isPresent()) return new Named("song", song.get().title());
    final Optional<Show> show = shows.find(id);
    if (show.isPresent()) return new Named("slideshow", show.get().title());
    final Optional<Gift> gift = gifts.find(id);
    // A gift page is named after the song it gives.
    final String title = gift.flatMap(g -> songs.find(g.songId())).map(Song::title).orElse("");
    return new Named(gift.isPresent() ? "gift" : "", title);
  }

  private boolean kept(final String kind, final String id) {
    if (SONGS.equals(kind)) return songs.find(id).isPresent();
    if (SHOWS.equals(kind)) return shows.find(id).isPresent();
    return gifts.find(id).isPresent();
  }
}
