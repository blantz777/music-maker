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
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.blantz.appcommons.GuardedFetcher;
import net.blantz.appcommons.Makers;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The slideshow page's API: starting a slideshow from a song or an uploaded recording, polling it,
 * its audio and pictures, and its MP4.
 */
@RestController
@RequestMapping("/api/shows")
public class ShowController {

  /** Longest title kept. */
  static final int TITLE_MAX = 80;

  /** Longest description of the pictures kept. */
  static final int ABOUT_MAX = 1000;

  private final ShowJobs jobs;
  private final ShowStore store;
  private final MusicMakerProperties props;
  private final GuardedFetcher fetcher;
  private final Makers makers;
  private final FairShare gate;
  private final Shelf shelf;
  private final Safety safety;
  private final String publicUrl;

  /**
   * Creates the controller.
   *
   * @param jobs puts slideshows together
   * @param store keeps them
   * @param props how many photos one slideshow takes
   * @param fetcher downloads a recording given as a link
   * @param makers knows who made each slideshow
   * @param gate decides whether a visitor may make one more
   * @param shelf drops what gives way
   * @param safety checks a visitor's words, and knows what was reported
   * @param publicUrl where Music Maker is reached from outside the home network ({@code
   *     music-maker.public-url}), which a slideshow's link to share then starts with; blank for
   *     none
   */
  // One collaborator per thing a slideshow needs.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  @Autowired
  public ShowController(
      final ShowJobs jobs,
      final ShowStore store,
      final MusicMakerProperties props,
      final GuardedFetcher fetcher,
      final Makers makers,
      final FairShare gate,
      final Shelf shelf,
      final Safety safety,
      @Value("${music-maker.public-url:}") final String publicUrl) {
    this.safety = safety;
    this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
    this.gate = gate;
    this.shelf = shelf;
    this.makers = makers;
    this.fetcher = fetcher;
    this.jobs = jobs;
    this.store = store;
    this.props = props;
  }

  /** Said when a link brings back a web page, not a recording. */
  static final String NOT_AUDIO =
      "That link goes to a web page, not an audio file. Use a link straight to the file"
          + " (ending in .mp3 or .m4a), or an Apple Music song link.";

  /**
   * Starts a slideshow.
   *
   * @param title its title (optional: a song's title, or an uploaded recording's file name, is
   *     taken instead)
   * @param songId the Music Maker song it plays, or
   * @param audio an uploaded recording, or
   * @param audioUrl a web link to a recording, which is downloaded; or an Apple Music link to one
   *     song, whose 30-second preview is
   * @param about what painted pictures should bring out (a song or uploaded audio, no photos;
   *     optional: the recording's own words are heard and followed either way)
   * @param photos the user's photos; none has the pictures painted
   * @param showId a kept slideshow of the visitor's own to make again: its recording is played (or
   *     its song, while that is kept), so none needs sending; an upload or a link wins over it
   * @return 202 {@code {"id"}} to poll; 400 {@code {"error"}} when something is missing, or a
   *     visitor's words can't be used; 403 for someone else's slideshow to make again and 404 if
   *     there is none, or it is reported; 429 {@code {"error"}} when the visitor has had their
   *     share, too many slideshows are in the making, or as many as are kept are kept
   * @throws IOException if an upload can't be kept
   */
  @PostMapping
  public ResponseEntity<Map<String, String>> create(
      @RequestParam(defaultValue = "") final String title,
      @RequestParam(defaultValue = "") final String songId,
      @RequestParam(required = false) final @Nullable MultipartFile audio,
      @RequestParam(defaultValue = "") final String audioUrl,
      @RequestParam(defaultValue = "") final String about,
      @RequestParam(required = false) final @Nullable List<MultipartFile> photos,
      @RequestParam(defaultValue = "") final String showId)
      throws IOException {
    final List<MultipartFile> given =
        photos == null ? List.of() : photos.stream().filter(p -> !p.isEmpty()).toList();
    final boolean upload = audio != null && !audio.isEmpty();
    final String described = clean(about, ABOUT_MAX);
    // An upload wins over a link: the link is only looked at where there is no upload.
    final String link = audioUrl.strip();
    // A slideshow made again plays what the first one plays; only its maker makes it again.
    final String again = upload || !link.isEmpty() ? "" : showId.strip();
    final Optional<Show> first = store.find(again).filter(this::shown);
    if (!again.isEmpty() && first.isEmpty()) return ResponseEntity.notFound().build();
    if (first.isPresent() && !makers.may(again)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }
    final String song =
        upload || !link.isEmpty() ? "" : first.map(Show::songId).orElse(songId.strip());
    final String problem =
        problem(!song.isEmpty() || upload || !link.isEmpty() || first.isPresent(), given.size());
    if (problem != null) return ResponseEntity.badRequest().body(Map.of("error", problem));
    // What a visitor from outside typed is read before anything is made of it (cluster-build#51),
    // and before the day's share is asked for, so that refused words use none of it. The title can
    // come from the recording's file name or its link, so those are read too.
    final String unfit =
        safety.words(
            clean(title, TITLE_MAX),
            described,
            upload ? named(java.util.Objects.requireNonNull(audio)) : link);
    if (unfit != null) return ResponseEntity.badRequest().body(Map.of("error", unfit));
    // The name its maker goes by is shown beside the slideshow, so it is read too.
    final String unnamed = safety.makerName();
    if (unnamed != null) return ResponseEntity.badRequest().body(Map.of("error", unnamed));
    // Asked before a link is fetched or an upload kept, so that a refusal costs nothing.
    final List<String> all = store.list().stream().map(Show::id).toList();
    final List<String> unfinished = jobs.unfinished();
    // A maker keeps only so many: their oldest make room, never someone else's.
    final List<String> past = makers.past(all);
    // Past that, an outside slideshow past its guaranteed time gives way when the shelf is full.
    final int held = all.size() - past.size() + unfinished.size();
    final List<String> giving = Shelf.room(shelf.spareShows(), past, held, store.most());
    final String refused = gate.start(unfinished, held - giving.size(), store.most());
    if (refused != null) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", refused));
    }
    Path recording = null;
    String name = null;
    if (upload) {
      recording = keep(java.util.Objects.requireNonNull(audio));
      name = audio.getOriginalFilename();
    } else if (!link.isEmpty()) {
      recording = store.upload();
      try {
        if (AppleMusic.is(link)) {
          // A song on Apple Music can't be downloaded, only the preview Apple publishes for it.
          final AppleMusic.Track track = AppleMusic.find(link, fetcher);
          fetcher.fetch(track.previewUrl(), recording);
          name = track.title() + ".m4a";
        } else {
          name = fetcher.fetch(link, recording).getPath();
        }
      } catch (GuardedFetcher.Refused e) {
        Files.deleteIfExists(recording);
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      if (Media.text(recording)) {
        // A page that plays the song (Spotify, YouTube, a share page) comes back as HTML.
        Files.deleteIfExists(recording);
        return ResponseEntity.badRequest().body(Map.of("error", NOT_AUDIO));
      }
    }
    final List<Path> kept = new ArrayList<>();
    for (final MultipartFile photo : given) kept.add(keep(photo));
    // Where the recording came from is kept with the slideshow: the link, or the file's name.
    String source =
        clean(upload ? java.util.Objects.requireNonNullElse(name, "") : link, ABOUT_MAX);
    String called = titled(title, name);
    if (first.isPresent()) {
      // The first one's own recording, in case its song is no longer kept; its title unless
      // another was asked for, and where its recording came from.
      recording = store.upload();
      Files.copy(
          store.folder(again).resolve("audio.mp3"),
          recording,
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      if (called.isEmpty()) called = first.get().title();
      source = store.answers(again).map(ShowAnswers::source).orElse("");
    }
    // A title that was not typed (a file's name, where a link ended up after its redirects, a
    // song's name at Apple Music, the first slideshow's) is read as it will be shown.
    final String untitled = called.equals(clean(title, TITLE_MAX)) ? null : safety.words(called);
    if (untitled != null) {
      if (recording != null) Files.deleteIfExists(recording);
      for (final Path photo : kept) Files.deleteIfExists(photo);
      return ResponseEntity.badRequest().body(Map.of("error", untitled));
    }
    final ShowJobs.Request request =
        new ShowJobs.Request(called, song, recording, described, kept, source);
    for (final String old : past) shelf.dropShow(old);
    for (final String old : giving) shelf.dropShow(old);
    // A visitor's photos and painted pictures are looked at in the job, before they are kept.
    final String id = safety.checked() ? jobs.submit(request, true) : jobs.submit(request);
    makers.claim(id);
    // Who asked for it, kept for the owner alone and longer than the slideshow itself.
    safety.record(id, "slideshow");
    return ResponseEntity.accepted().body(Map.of("id", id));
  }

  /** As the request above, for a slideshow that is not another one made again. */
  ResponseEntity<Map<String, String>> create(
      final String title,
      final String songId,
      final @Nullable MultipartFile audio,
      final String audioUrl,
      final String about,
      final @Nullable List<MultipartFile> photos)
      throws IOException {
    return create(title, songId, audio, audioUrl, about, photos, "");
  }

  /**
   * What a kept slideshow was made from, for its maker alone, who makes it again with it: the
   * description may say how people look. One made before answers were kept has none.
   *
   * @param id the slideshow's id
   * @return the description, and whether its pictures were painted; 403 for someone else's
   *     slideshow; 404 if there is none, or it is reported
   */
  @GetMapping("/{id}/answers")
  public ResponseEntity<Map<String, Object>> answers(@PathVariable final String id) {
    final Optional<Show> show = store.find(id).filter(this::shown);
    if (show.isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    final Map<String, Object> view = new LinkedHashMap<>();
    view.put("about", store.answers(id).map(ShowAnswers::about).orElse(""));
    view.put("painted", show.get().painted());
    return ResponseEntity.ok(view);
  }

  /** As {@link #create(String, String, MultipartFile, String, String, List)}, without a link. */
  ResponseEntity<Map<String, String>> create(
      final String title,
      final String songId,
      final @Nullable MultipartFile audio,
      final String about,
      final @Nullable List<MultipartFile> photos)
      throws IOException {
    return create(title, songId, audio, "", about, photos);
  }

  /**
   * Renames a kept slideshow.
   *
   * @param id the slideshow's id
   * @param body {@code {"title"}}
   * @return 204 once renamed; 400 without a title, or {@code {"error"}} for a visitor's title that
   *     can't be used; 403 for someone else's; 404 if there is no such slideshow, or it is reported
   * @throws IOException if it can't be written
   */
  @PatchMapping("/{id}")
  public ResponseEntity<Map<String, String>> rename(
      @PathVariable final String id, @RequestBody final Map<String, String> body)
      throws IOException {
    final String title = clean(body.getOrDefault("title", ""), TITLE_MAX);
    if (title.isEmpty()) return ResponseEntity.badRequest().build();
    if (store.find(id).isEmpty() || !shown(id)) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    final String unfit = safety.words(title);
    if (unfit != null) return ResponseEntity.badRequest().body(Map.of("error", unfit));
    store.rename(id, title);
    jobs.forget(id);
    return ResponseEntity.noContent().build();
  }

  /** What is missing, as a sentence for the page, or {@code null}. */
  private @Nullable String problem(final boolean audio, final int photos) {
    if (!audio) return "Please choose a song or an audio file.";
    if (photos > props.maxPhotos()) {
      return "Please choose at most " + props.maxPhotos() + " photos.";
    }
    return null;
  }

  /**
   * Where a slideshow is.
   *
   * @param id the id {@link #create} returned
   * @return the job, with what the player needs once it is done; 404 if unknown, or reported
   */
  @GetMapping("/{id}")
  public ResponseEntity<Map<String, Object>> show(@PathVariable final String id) {
    final Optional<ShowJobs.Job> job = jobs.get(id).filter(j -> shown(id));
    if (job.isEmpty()) return ResponseEntity.notFound().build();
    final Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", id);
    view.put("stage", job.get().stage());
    view.put("title", job.get().title());
    view.put("done", job.get().done());
    view.put("total", job.get().total());
    if (job.get().error() != null) view.put("error", job.get().error());
    if (job.get().stage() == ShowJobs.Stage.WAITING) {
      final ShowJobs.Ahead ahead = jobs.ahead(id);
      view.put("ahead", ahead.shows());
      view.put("wait", ahead.seconds());
    }
    store
        .find(id)
        .ifPresent(
            s -> {
              view.put("songId", s.songId());
              view.put("seconds", s.seconds());
              view.put("slides", s.slides());
              view.put("fade", Timeline.FADE);
              view.put("timeline", Timeline.of(s.seconds(), s.slides(), s.painted()));
              view.put("video", jobs.video(id));
              // With a public address the link opens for anyone; without one the page makes
              // the link from its own address.
              if (!publicUrl.isEmpty()) view.put("link", publicUrl + "/?show=" + id);
            });
    // Only the owner is ever shown a reported slideshow.
    if (safety.hidden(id)) view.put("reported", true);
    return ResponseEntity.ok(view);
  }

  /**
   * The slideshows made so far.
   *
   * @return id, title, the song it plays (empty for uploaded audio), picture count and when, newest
   *     first. A reported slideshow is listed for the owner alone, marked {@code reported}
   */
  @GetMapping
  public List<Map<String, Object>> shows() {
    return store.list().stream().filter(this::shown).map(this::view).toList();
  }

  private Map<String, Object> view(final Show s) {
    final Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", s.id());
    view.put("title", s.title());
    view.put("songId", s.songId());
    view.put("slides", s.slides());
    view.put("by", makers.by(s.id()));
    view.put("mine", makers.may(s.id()));
    view.put("created", s.created().toString());
    if (safety.hidden(s.id())) view.put("reported", true);
    return view;
  }

  /**
   * Whether the visitor may see a slideshow: a reported one, or one that plays a reported song, is
   * the owner's alone to look at.
   */
  private boolean shown(final Show show) {
    return safety.shown(show.id()) && safety.shown(show.songId());
  }

  /** As {@link #shown(Show)}; a slideshow still in the making has no song to go by yet. */
  private boolean shown(final String id) {
    return store.find(id).map(this::shown).orElseGet(() -> safety.shown(id));
  }

  /**
   * Deletes a kept slideshow, with its pictures, audio and video.
   *
   * @param id the slideshow's id
   * @return 204 once it is gone; 403 for someone else's; 404 if there is no such slideshow
   * @throws IOException if its report can't be removed
   */
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> delete(@PathVariable final String id) throws IOException {
    if (store.find(id).isEmpty()) return ResponseEntity.notFound().build();
    if (!makers.may(id)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    shelf.dropShow(id);
    safety.restore(id);
    return ResponseEntity.noContent().build();
  }

  /**
   * A slideshow's audio.
   *
   * @param id the slideshow's id
   * @return the MP3; 404 if there is none
   */
  @GetMapping("/{id}/audio")
  public ResponseEntity<FileSystemResource> audio(@PathVariable final String id) {
    return file(id, "audio.mp3", "audio/mpeg");
  }

  /**
   * One of a slideshow's pictures.
   *
   * @param id the slideshow's id
   * @param n which picture, from 0
   * @return the JPEG; 404 if there is none
   */
  @GetMapping("/{id}/slides/{n}")
  public ResponseEntity<FileSystemResource> slide(
      @PathVariable final String id, @PathVariable final int n) {
    return file(id, "slide-" + n + ".jpg", MediaType.IMAGE_JPEG_VALUE);
  }

  /**
   * Starts making a slideshow's MP4.
   *
   * @param id the slideshow's id
   * @return 202 {@code {"video"}} (making, or ready already); 404 if there is no such slideshow, or
   *     it is reported; 429 {@code {"error"}} when too many MP4s are waiting to be made
   */
  @PostMapping("/{id}/video")
  public ResponseEntity<Map<String, Object>> film(@PathVariable final String id) {
    if (!shown(id)) return ResponseEntity.notFound().build();
    final String refused = jobs.video(id) == ShowJobs.Video.NONE ? gate.film(jobs.filming()) : null;
    if (refused != null && store.find(id).isPresent()) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", refused));
    }
    if (!jobs.film(id)) return ResponseEntity.notFound().build();
    return ResponseEntity.accepted().body(Map.of("video", jobs.video(id)));
  }

  /**
   * A slideshow's MP4.
   *
   * @param id the slideshow's id
   * @return the MP4, named after the slideshow; 404 if it hasn't been made
   */
  @GetMapping("/{id}/video")
  public ResponseEntity<FileSystemResource> video(@PathVariable final String id) {
    final String title =
        store.find(id).map(Show::title).orElse("").replaceAll("[^\\p{L}\\p{N} '-]", "").strip();
    return store
        .file(id, "video.mp4")
        .filter(mp4 -> shown(id))
        .map(
            mp4 ->
                ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("video/mp4"))
                    .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\""
                            + (title.isEmpty() ? "slideshow" : title)
                            + ".mp4\"")
                    .body(new FileSystemResource(mp4)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  private ResponseEntity<FileSystemResource> file(
      final String id, final String name, final String type) {
    return store
        .file(id, name)
        // A reported slideshow's files are hidden with it.
        .filter(f -> shown(id))
        .map(
            f ->
                ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(type))
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(30)))
                    .body(new FileSystemResource(f)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /** The upload as a file of ours: the request's own copy is gone when the request ends. */
  private Path keep(final MultipartFile upload) throws IOException {
    final Path file = store.upload();
    upload.transferTo(file);
    return file;
  }

  /**
   * The title asked for, or else the recording's file name (an upload's, or the end of a link)
   * without its folders and extension ("Road_trip.m4a" is "Road trip"). Empty when neither says
   * anything.
   */
  private static String titled(final String title, final @Nullable String file) {
    final String asked = clean(title, TITLE_MAX);
    if (!asked.isEmpty() || file == null) return asked;
    final String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
    final int dot = name.lastIndexOf('.');
    return clean((dot > 0 ? name.substring(0, dot) : name).replace('_', ' '), TITLE_MAX);
  }

  /** An upload's file name as it was sent; empty for none. */
  private static String named(final MultipartFile upload) {
    final String name = upload.getOriginalFilename();
    return name == null ? "" : clean(name, TITLE_MAX);
  }

  /** One line, without control characters, at most {@code max} long. */
  static String clean(final String value, final int max) {
    final String oneLine = value.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    return oneLine.substring(0, Math.min(oneLine.length(), max)).strip();
  }
}
