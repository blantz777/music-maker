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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.Makers;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The Music Maker page's API: the wizard's choices, starting a song, polling it, playing it. */
@RestController
@RequestMapping("/api")
public class SongController {

  private final SongJobs jobs;
  private final SongStore store;
  private final CoverJobs covers;
  private final Makers makers;
  private final FairShare gate;
  private final Shelf shelf;
  private final Keep keep;
  private final Safety safety;

  /**
   * Creates the controller.
   *
   * @param jobs makes songs
   * @param store keeps them
   * @param covers paints their covers
   * @param makers knows who made each song
   * @param gate decides whether a visitor may make one more
   * @param shelf drops what gives way
   * @param keep how long things are kept
   * @param safety checks a visitor's words, and knows what was reported
   */
  public SongController(
      final SongJobs jobs,
      final SongStore store,
      final CoverJobs covers,
      final Makers makers,
      final FairShare gate,
      final Shelf shelf,
      final Keep keep,
      final Safety safety) {
    this.safety = safety;
    this.gate = gate;
    this.shelf = shelf;
    this.keep = keep;
    this.makers = makers;
    this.jobs = jobs;
    this.store = store;
    this.covers = covers;
  }

  /**
   * The choices the wizard offers.
   *
   * @return occasions, relationships, styles, tones, tempos, lengths and voices
   */
  @GetMapping("/choices")
  public Map<String, Object> choices() {
    final Map<String, Object> choices = new java.util.LinkedHashMap<>(Catalog.choices());
    // A visitor from outside is told how long what they make is kept; at home it is kept.
    if (makers.visiting()) {
      choices.put("keeping", Map.of("hours", keep.safeHours(), "giftDays", keep.giftDays()));
      choices.put("demo", gate.demo());
    }
    return choices;
  }

  /**
   * A challenge the page answers before it starts a song or slideshow from outside.
   *
   * @return the challenge and how much work its answer takes
   */
  @GetMapping("/proof")
  public Map<String, Object> proof() {
    return gate.challenge();
  }

  /**
   * Starts a song.
   *
   * @param request the wizard's answers
   * @return 202 {@code {"id"}} to poll; 400 {@code {"error"}} when a name is missing (for an
   *     instrumental, its title or feeling; for a brought song, its title or lyrics), or a
   *     visitor's answers can't be used; 429 {@code {"error"}} when the visitor has had their
   *     share, too many songs are in the making, or as many as are kept are kept
   * @throws IOException if the maker's oldest song can't be dropped to make room
   */
  @PostMapping("/songs")
  public ResponseEntity<Map<String, String>> create(@RequestBody final SongRequest request)
      throws IOException {
    final String problem = request.problem();
    if (problem != null) return ResponseEntity.badRequest().body(Map.of("error", problem));
    // What a visitor from outside typed is read before anything is made of it (cluster-build#51),
    // and before the day's share is asked for, so that refused words use none of it.
    final String unfit = unfit(typed(request));
    if (unfit != null) return ResponseEntity.badRequest().body(Map.of("error", unfit));
    return start(request, null);
  }

  /**
   * The answers a kept song was made from, for its maker alone: they hold what was said about two
   * people, and everyone can open every song. The page fills the questions with them for another
   * take or a change of answers.
   *
   * @param id the song's id
   * @return the answers; 403 for someone else's song; 404 if there is no such song, or it is
   *     reported
   */
  @GetMapping("/songs/{id}/answers")
  public ResponseEntity<SongRequest> answers(@PathVariable final String id) {
    final Optional<Song> song = store.find(id).filter(s -> safety.shown(id));
    if (song.isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    return ResponseEntity.ok(song.get().request());
  }

  /**
   * What another take of a kept song changes. Everything is optional: a blank keeps the song's own.
   *
   * @param title the take's title
   * @param lyrics its lyrics, as the maker changed them
   * @param style a {@link Catalog.Style} id, or a style typed in
   * @param voice a {@link Catalog.Voice} id
   * @param tempo a {@link Catalog.Tempo} id
   */
  public record Take(
      @Nullable String title,
      @Nullable String lyrics,
      @Nullable String style,
      @Nullable String voice,
      @Nullable String tempo) {}

  /**
   * Starts another take of a kept song that keeps its lyrics, or sings them as its maker changed
   * them: nothing is written, only sung. The take is a song of its own, kept with the first one's
   * answers; the first one stays.
   *
   * @param id the kept song's id
   * @param take what to change
   * @return 202 {@code {"id"}} to poll; 400 {@code {"error"}} when a visitor's words can't be used;
   *     403 for someone else's song; 404 if there is no such song, or it is reported; 429 as {@link
   *     #create(SongRequest)} answers it
   * @throws IOException if the maker's oldest song can't be dropped to make room
   */
  @PostMapping("/songs/{id}/takes")
  public ResponseEntity<Map<String, String>> take(
      @PathVariable final String id, @RequestBody final Take take) throws IOException {
    final Optional<Song> kept = store.find(id).filter(s -> safety.shown(id));
    if (kept.isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    final Song song = kept.get();
    final SongRequest sounding = song.request().sounding(take.style(), take.voice(), take.tempo());
    final String title = ShowController.clean(or(take.title()), ShowController.TITLE_MAX);
    final String typed = LyricsWriter.typed(or(take.lyrics()));
    final Lyrics lyrics =
        new Lyrics(title.isEmpty() ? song.title() : title, typed.isEmpty() ? song.lyrics() : typed);
    // A brought song's answers hold its lyrics: the take's go with the take.
    final SongRequest request = sounding.worded(lyrics.title(), lyrics.text());
    final String custom = Catalog.style(request.style()).isPresent() ? "" : request.style();
    final String unfit = unfit(lyrics.title(), lyrics.text(), custom);
    if (unfit != null) return ResponseEntity.badRequest().body(Map.of("error", unfit));
    return start(request, lyrics);
  }

  /**
   * Why a song can't be made of these words, or under the name its maker goes by (it is shown
   * beside the song); {@code null} when both are fine.
   */
  private @Nullable String unfit(final String... words) {
    final String unfit = safety.words(words);
    return unfit != null ? unfit : safety.makerName();
  }

  private static String or(final @Nullable String given) {
    return given == null ? "" : given;
  }

  /** Makes room, asks whether one more may be made, and starts it. */
  private ResponseEntity<Map<String, String>> start(
      final SongRequest request, final @Nullable Lyrics given) throws IOException {
    final List<String> kept = store.list().stream().map(Song::id).toList();
    final List<String> unfinished = jobs.unfinished();
    // A maker keeps only so many: their oldest make room, never someone else's.
    final List<String> past = makers.past(kept);
    // Past that, an outside song past its guaranteed time gives way when the shelf is full.
    final int held = kept.size() - past.size() + unfinished.size();
    final List<String> giving = Shelf.room(shelf.spareSongs(), past, held, store.most());
    final String refused = gate.start(unfinished, held - giving.size(), store.most());
    if (refused != null) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", refused));
    }
    for (final String old : past) shelf.dropSong(old);
    for (final String old : giving) shelf.dropSong(old);
    // A visitor's lyrics and cover are looked at in the job, before they are kept.
    final String id =
        given != null
            ? jobs.submit(request, safety.checked(), given)
            : safety.checked() ? jobs.submit(request, true) : jobs.submit(request);
    makers.claim(id);
    // Who asked for it, kept for the owner alone and longer than the song itself.
    safety.record(id, "song");
    return ResponseEntity.accepted().body(Map.of("id", id));
  }

  /**
   * The answers that are free text: everything but the choices from a fixed list, which are used
   * only as the catalog spells them.
   */
  private static String[] typed(final SongRequest r) {
    return new String[] {
      r.to(),
      r.from(),
      r.toSoundsLike(),
      r.fromSoundsLike(),
      r.occasion(),
      r.relationship(),
      Catalog.style(r.style()).isPresent() ? "" : r.style(),
      r.howMet(),
      r.thinkOf(),
      r.facts(),
      r.cover(),
      r.avoid(),
      r.title(),
      r.feeling(),
      r.words()
    };
  }

  /**
   * Where a song is.
   *
   * @param id the id {@link #create(SongRequest)} returned
   * @return the job; 404 if unknown, or reported
   */
  @GetMapping("/songs/{id}")
  public ResponseEntity<SongJobs.Job> song(@PathVariable final String id) {
    return ResponseEntity.of(jobs.get(id).filter(j -> safety.shown(id)));
  }

  /**
   * The songs made so far.
   *
   * @return id, title, who it is for (or {@code instrumental}, or {@code own} for a song sung to
   *     its maker's lyrics), who made it, when, and whether the visitor may rename or delete it
   *     ({@code mine}); newest first. A reported song is listed for the owner alone, marked {@code
   *     reported}
   */
  @GetMapping("/songs")
  public List<Map<String, Object>> songs() {
    return store.list().stream().filter(s -> safety.shown(s.id())).map(this::view).toList();
  }

  private Map<String, Object> view(final Song s) {
    final Map<String, Object> view = new java.util.LinkedHashMap<>();
    view.put("id", s.id());
    view.put("title", s.title());
    view.put("to", s.request().to());
    if (s.request().instrumental()) view.put("instrumental", true);
    if (s.request().own()) view.put("own", true);
    view.put("by", makers.by(s.id()));
    view.put("mine", makers.may(s.id()));
    view.put("created", s.created().toString());
    // Only the owner is ever shown a reported song.
    if (safety.hidden(s.id())) view.put("reported", true);
    return view;
  }

  /**
   * Renames a kept song.
   *
   * @param id the song's id
   * @param body {@code {"title"}}
   * @return 204 once renamed; 400 without a title, or {@code {"error"}} for a visitor's title that
   *     can't be used; 403 for someone else's; 404 if there is no such song, or it is reported
   * @throws IOException if it can't be written
   */
  @PatchMapping("/songs/{id}")
  public ResponseEntity<Map<String, String>> rename(
      @PathVariable final String id, @RequestBody final Map<String, String> body)
      throws IOException {
    final String title =
        ShowController.clean(body.getOrDefault("title", ""), ShowController.TITLE_MAX);
    if (title.isEmpty()) return ResponseEntity.badRequest().build();
    if (store.find(id).isEmpty() || !safety.shown(id)) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    final String unfit = safety.words(title);
    if (unfit != null) return ResponseEntity.badRequest().body(Map.of("error", unfit));
    store.rename(id, title);
    jobs.forget(id);
    return ResponseEntity.noContent().build();
  }

  /**
   * Deletes a kept song, with its audio and cover.
   *
   * @param id the song's id
   * @return 204 once it is gone; 403 for someone else's; 404 if there is no such song
   * @throws IOException if a file can't be deleted
   */
  @DeleteMapping("/songs/{id}")
  public ResponseEntity<Void> delete(@PathVariable final String id) throws IOException {
    if (store.find(id).isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    shelf.dropSong(id);
    safety.restore(id);
    return ResponseEntity.noContent().build();
  }

  /**
   * A finished song's audio.
   *
   * @param id the song's id
   * @return the MP3, named after the song; 404 if there is none, or the song is reported
   */
  @GetMapping("/songs/{id}/audio")
  public ResponseEntity<FileSystemResource> audio(@PathVariable final String id) {
    return store
        .audio(id)
        .filter(mp3 -> safety.shown(id))
        .map(
            mp3 ->
                ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("audio/mpeg"))
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)))
                    .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + fileName(id) + "\"")
                    .body(new FileSystemResource(mp3)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /**
   * A finished song's cover, which is painted after the song is made.
   *
   * @param id the song's id
   * @return 200 with the JPEG; 202 while it is being painted; 404 if there is none, or the song is
   *     reported
   */
  @GetMapping("/songs/{id}/cover")
  public ResponseEntity<FileSystemResource> cover(@PathVariable final String id) {
    if (!safety.shown(id)) return ResponseEntity.notFound().build();
    if (covers.state(id) == CoverJobs.State.PAINTING) return ResponseEntity.accepted().build();
    return store
        .cover(id)
        .map(
            jpeg ->
                ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_JPEG)
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)))
                    .body(new FileSystemResource(jpeg)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /** "Happy Birthday Dana.mp3": the title without anything a file name can't hold. */
  private String fileName(final String id) {
    final String title =
        store.find(id).map(Song::title).orElse("").replaceAll("[^\\p{L}\\p{N} '-]", "").strip();
    return (title.isEmpty() ? "song" : title) + ".mp3";
  }
}
