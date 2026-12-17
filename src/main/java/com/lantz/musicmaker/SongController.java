package com.lantz.musicmaker;

import com.lantz.appcommons.Makers;
import java.io.IOException;
import java.util.List;
import java.util.Map;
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

  /**
   * Creates the controller.
   *
   * @param jobs makes songs
   * @param store keeps them
   * @param covers paints their covers
   * @param makers knows who made each song
   * @param gate decides whether a visitor may make one more
   */
  public SongController(
      final SongJobs jobs,
      final SongStore store,
      final CoverJobs covers,
      final Makers makers,
      final FairShare gate,
      final Shelf shelf,
      final Keep keep) {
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
   * @return 202 {@code {"id"}} to poll; 400 {@code {"error"}} when a name is missing; 429 {@code
   *     {"error"}} when the visitor has had their share, too many songs are in the making, or as
   *     many as are kept are kept
   * @throws IOException if the maker's oldest song can't be dropped to make room
   */
  @PostMapping("/songs")
  public ResponseEntity<Map<String, String>> create(@RequestBody final SongRequest request)
      throws IOException {
    final String problem = request.problem();
    if (problem != null) return ResponseEntity.badRequest().body(Map.of("error", problem));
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
    final String id = jobs.submit(request);
    makers.claim(id);
    return ResponseEntity.accepted().body(Map.of("id", id));
  }

  /**
   * Where a song is.
   *
   * @param id the id {@link #create(SongRequest)} returned
   * @return the job; 404 if unknown
   */
  @GetMapping("/songs/{id}")
  public ResponseEntity<SongJobs.Job> song(@PathVariable final String id) {
    return ResponseEntity.of(jobs.get(id));
  }

  /**
   * The songs made so far.
   *
   * @return id, title, who it is for, who made it, when, and whether the visitor may rename or
   *     delete it ({@code mine}); newest first
   */
  @GetMapping("/songs")
  public List<Map<String, Object>> songs() {
    return store.list().stream()
        .map(
            s ->
                Map.<String, Object>of(
                    "id", s.id(),
                    "title", s.title(),
                    "to", s.request().to(),
                    "by", makers.by(s.id()),
                    "mine", makers.may(s.id()),
                    "created", s.created().toString()))
        .toList();
  }

  /**
   * Renames a kept song.
   *
   * @param id the song's id
   * @param body {@code {"title"}}
   * @return 204 once renamed; 400 without a title; 403 for someone else's; 404 if there is no such
   *     song
   * @throws IOException if it can't be written
   */
  @PatchMapping("/songs/{id}")
  public ResponseEntity<Void> rename(
      @PathVariable final String id, @RequestBody final Map<String, String> body)
      throws IOException {
    final String title =
        ShowController.clean(body.getOrDefault("title", ""), ShowController.TITLE_MAX);
    if (title.isEmpty()) return ResponseEntity.badRequest().build();
    if (store.find(id).isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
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
    return ResponseEntity.noContent().build();
  }

  /**
   * A finished song's audio.
   *
   * @param id the song's id
   * @return the MP3, named after the song; 404 if there is none
   */
  @GetMapping("/songs/{id}/audio")
  public ResponseEntity<FileSystemResource> audio(@PathVariable final String id) {
    return store
        .audio(id)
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
   * @return 200 with the JPEG; 202 while it is being painted; 404 if there is none
   */
  @GetMapping("/songs/{id}/cover")
  public ResponseEntity<FileSystemResource> cover(@PathVariable final String id) {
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
