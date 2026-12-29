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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * What ffmpeg does for Music Maker: an audio file's length, any audio as MP3, any picture as a JPEG
 * of a sensible size, a cover set into an MP3, and a slideshow as an MP4.
 */
@Service
public class Media {

  /** The MP4's width. */
  static final int WIDTH = 1280;

  /** The MP4's height. */
  static final int HEIGHT = 720;

  /** The MP4's frames per second. */
  static final int FPS = 25;

  /** How far a picture is zoomed while it is on screen (1.1 is ten percent). */
  static final double ZOOM = 0.10;

  /** How long a conversion may take. */
  static final Duration QUICK = Duration.ofMinutes(2);

  /** How long the MP4 may take. */
  static final Duration SLOW = Duration.ofMinutes(20);

  /** What ffmpeg may open while it reads an input. */
  static final String PROTOCOLS = "file,pipe";

  /** How much of a file is looked at to tell text from a recording or a picture. */
  static final int HEAD = 512;

  private final MusicMakerProperties props;
  private final Commands commands;

  /**
   * Creates the service.
   *
   * @param props where ffmpeg and ffprobe are
   * @param commands runs them
   */
  public Media(final MusicMakerProperties props, final Commands commands) {
    this.props = props;
    this.commands = commands;
  }

  /**
   * An audio file's length.
   *
   * @param audio the file
   * @return its length in seconds
   * @throws IOException if it isn't audio ffprobe can read
   * @throws InterruptedException if the wait is interrupted
   */
  public double seconds(final Path audio) throws IOException, InterruptedException {
    final Commands.Result probe =
        commands.run(
            List.of(
                props.ffprobe(),
                "-v",
                "error",
                "-select_streams",
                "a:0",
                "-show_entries",
                "format=duration",
                "-of",
                "default=nw=1:nk=1",
                audio.toString()),
            QUICK);
    try {
      final double seconds = Double.parseDouble(probe.output().strip());
      if (probe.exit() == 0 && seconds > 0) return seconds;
    } catch (NumberFormatException e) {
      // Not a number: reported below.
    }
    throw new IOException("ffprobe found no audio in " + audio.getFileName());
  }

  /**
   * Writes any audio file as an MP3 every browser plays.
   *
   * @param in the audio as uploaded
   * @param mp3 the file to write
   * @throws IOException if ffmpeg can't read it
   * @throws InterruptedException if the wait is interrupted
   */
  public void writeMp3(final Path in, final Path mp3) throws IOException, InterruptedException {
    writeMp3(in, mp3, 0);
  }

  /**
   * As {@link #writeMp3(Path, Path)}, writing no more than the recording's first {@code seconds}: a
   * recording that is far too long is not converted to its end only to be refused.
   *
   * @param in the audio as uploaded
   * @param mp3 the file to write
   * @param seconds the most that is written
   * @throws IOException if ffmpeg can't read it
   * @throws InterruptedException if the wait is interrupted
   */
  public void writeMp3(final Path in, final Path mp3, final long seconds)
      throws IOException, InterruptedException {
    refuseText(in);
    ffmpeg(QUICK, true, mp3Args(in, mp3, seconds).toArray(String[]::new));
  }

  private static List<String> mp3Args(final Path in, final Path mp3, final long seconds) {
    final List<String> args = new ArrayList<>(List.of("-i", in.toString()));
    if (seconds > 0) args.addAll(List.of("-t", Long.toString(seconds)));
    args.addAll(List.of("-vn", "-c:a", "libmp3lame", "-q:a", "2", "-f", "mp3", mp3.toString()));
    return args;
  }

  /**
   * Writes any picture as a JPEG no larger than {@code side} on its longer side, turned upright.
   *
   * @param in the picture as uploaded or painted
   * @param jpeg the file to write
   * @param side the longest side kept, in pixels
   * @throws IOException if ffmpeg can't read it
   * @throws InterruptedException if the wait is interrupted
   */
  public void writeJpeg(final Path in, final Path jpeg, final int side)
      throws IOException, InterruptedException {
    refuseText(in);
    final String scale =
        "scale='min(" + side + ",iw)':'min(" + side + ",ih)':force_original_aspect_ratio=decrease";
    try {
      ffmpeg(
          QUICK,
          true,
          "-i",
          in.toString(),
          "-vf",
          scale,
          "-frames:v",
          "1",
          "-q:v",
          "3",
          "-f",
          "mjpeg",
          jpeg.toString());
    } catch (IOException plain) {
      // An iPhone's HEIC photo is a grid of tiles that ffmpeg joins itself, and it refuses a plain
      // filter on the joined picture: ask for the joined picture by name instead.
      try {
        ffmpeg(
            QUICK,
            true,
            "-i",
            in.toString(),
            "-filter_complex",
            "[0:g:0]" + scale + "[o]",
            "-map",
            "[o]",
            "-frames:v",
            "1",
            "-q:v",
            "3",
            "-f",
            "mjpeg",
            jpeg.toString());
      } catch (IOException tiled) {
        plain.addSuppressed(tiled);
        throw plain;
      }
    }
  }

  /**
   * Writes a copy of an MP3 with a picture as its cover art and a title.
   *
   * @param mp3 the song
   * @param jpeg the cover
   * @param title the song's title
   * @param out the file to write
   * @throws IOException if ffmpeg fails
   * @throws InterruptedException if the wait is interrupted
   */
  public void withCover(final Path mp3, final Path jpeg, final String title, final Path out)
      throws IOException, InterruptedException {
    ffmpeg(
        QUICK,
        "-i",
        mp3.toString(),
        "-i",
        jpeg.toString(),
        "-map",
        "0:a",
        "-map",
        "1:v",
        "-c",
        "copy",
        "-id3v2_version",
        "3",
        "-metadata",
        "title=" + title,
        "-metadata:s:v",
        "comment=Cover (front)",
        "-disposition:v",
        "attached_pic",
        "-f",
        "mp3",
        out.toString());
  }

  /**
   * Writes a slideshow as an MP4: each picture slowly zoomed, fading into the next, over the audio.
   * A picture that isn't 16:9 sits on a blurred copy of itself.
   *
   * @param slides the pictures
   * @param timeline when each is on screen ({@link Timeline#of})
   * @param audio the audio
   * @param mp4 the file to write
   * @throws IOException if ffmpeg fails
   * @throws InterruptedException if the wait is interrupted
   */
  public void video(
      final List<Path> slides,
      final List<Timeline.Segment> timeline,
      final Path audio,
      final Path mp4)
      throws IOException, InterruptedException {
    final List<String> args = new ArrayList<>();
    final StringBuilder filter = new StringBuilder();
    double end = 0;
    String last = "v0";
    for (int i = 0; i < timeline.size(); i++) {
      final Timeline.Segment segment = timeline.get(i);
      args.add("-i");
      args.add(slides.get(segment.slide()).toString());
      filter.append(picture(i, segment.seconds(), segment.move()));
      if (i > 0) {
        filter.append(
            String.format(
                Locale.ROOT,
                "[%s][v%d]xfade=transition=fade:duration=%.3f:offset=%.3f[x%d];",
                last,
                i,
                Timeline.FADE,
                segment.start(),
                i));
        last = "x" + i;
      }
      end = segment.start() + segment.seconds();
    }
    args.addAll(
        List.of(
            "-i",
            audio.toString(),
            "-filter_complex",
            filter.substring(0, filter.length() - 1),
            "-map",
            "[" + last + "]",
            "-map",
            timeline.size() + ":a",
            "-c:v",
            "libx264",
            "-preset",
            "veryfast",
            "-crf",
            "20",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            "-t",
            String.format(Locale.ROOT, "%.3f", end),
            "-movflags",
            "+faststart",
            "-f",
            "mp4",
            mp4.toString()));
    ffmpeg(SLOW, args.toArray(String[]::new));
  }

  /**
   * The filters that turn input {@code i} into {@code [v<i>]}: fitted over a blurred fill, then
   * moved for as long as it is on screen: zoomed in (move 0) or out (1), or panned right (2) or
   * left (3) at full zoom.
   */
  static String picture(final int i, final double seconds, final int move) {
    final int frames = (int) Math.ceil(seconds * FPS);
    final String zoom =
        switch (move) {
          case 0 -> String.format(Locale.ROOT, "1+%.2f*on/%d", ZOOM, frames);
          case 1 -> String.format(Locale.ROOT, "%.2f-%.2f*on/%d", 1 + ZOOM, ZOOM, frames);
          default -> String.format(Locale.ROOT, "%.2f", 1 + ZOOM);
        };
    final String across =
        switch (move) {
          case 2 -> String.format(Locale.ROOT, "(iw-iw/zoom)*on/%d", frames);
          case 3 -> String.format(Locale.ROOT, "(iw-iw/zoom)*(1-on/%d)", frames);
          default -> "iw/2-(iw/zoom/2)";
        };
    final String size = WIDTH + ":" + HEIGHT;
    return "["
        + i
        + ":v]split[a"
        + i
        + "][b"
        + i
        + "];[a"
        + i
        + "]scale="
        + size
        + ":force_original_aspect_ratio=increase,crop="
        + size
        + ",boxblur=20:2[bg"
        + i
        + "];[b"
        + i
        + "]scale="
        + size
        + ":force_original_aspect_ratio=decrease[fg"
        + i
        + "];[bg"
        + i
        + "][fg"
        + i
        // Zoomed on a double-size frame: zoompan steps in whole pixels and would shake otherwise.
        + "]overlay=(W-w)/2:(H-h)/2,scale="
        + 2 * WIDTH
        + ":"
        + 2 * HEIGHT
        + ",zoompan=z='"
        + zoom
        + "':x='"
        + across
        + "':y='ih/2-(ih/zoom/2)':d="
        + frames
        + ":s="
        + WIDTH
        + "x"
        + HEIGHT
        + ":fps="
        + FPS
        + ",setsar=1,format=yuv420p[v"
        + i
        + "];";
  }

  /**
   * Whether a file is text. No recording or picture is, and to ffmpeg a text file can be a
   * playlist: a list of other files and addresses to read in its place, which a visitor's upload
   * must never be.
   *
   * @param file the file
   * @return true if its first {@value #HEAD} bytes hold no control character but line ends and
   *     tabs; false for an empty file or one that can't be read (ffmpeg says what is wrong with it)
   */
  static boolean text(final Path file) {
    final byte[] head = new byte[HEAD];
    final int read;
    try (InputStream in = Files.newInputStream(file)) {
      read = in.readNBytes(head, 0, HEAD);
    } catch (IOException e) {
      return false;
    }
    for (int i = 0; i < read; i++) {
      final int b = head[i] & 0xFF;
      final boolean space = b == '\t' || b == '\n' || b == '\r';
      if (b == 0x7F || (b < 0x20 && !space)) return false;
    }
    return read > 0;
  }

  /**
   * Whether a file begins the way a list of other sources does: ffmpeg's own list ({@code
   * ffconcat}), a playlist ({@code #EXTM3U}) or anything in angle brackets (a streaming manifest, a
   * web page), after a byte order mark and white space. {@link #text} alone doesn't catch these:
   * one control character in a comment makes such a file "not text", and ffmpeg reads it all the
   * same. No recording or picture this app takes begins like this.
   *
   * @param file the file
   * @return true if it does; false for a file that can't be read (ffmpeg says what is wrong)
   */
  static boolean script(final Path file) {
    final byte[] head = new byte[HEAD];
    int read;
    try (InputStream in = Files.newInputStream(file)) {
      read = in.readNBytes(head, 0, HEAD);
    } catch (IOException e) {
      return false;
    }
    int at = 0;
    // A byte order mark (UTF-8), then white space and the zero bytes of a wider encoding.
    if (read >= 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB) at = 3;
    while (at < read && (head[at] == 0 || Character.isWhitespace(head[at]))) at++;
    final String start =
        new String(head, at, read - at, java.nio.charset.StandardCharsets.ISO_8859_1)
            .toLowerCase(Locale.ROOT);
    return start.startsWith("ffconcat") || start.startsWith("#extm3u") || start.startsWith("<");
  }

  private static void refuseText(final Path in) throws IOException {
    if (text(in)) throw new IOException(in.getFileName() + " is text, not a recording or picture");
    if (script(in)) {
      throw new IOException(in.getFileName() + " is a list of sources, not a recording or picture");
    }
  }

  private void ffmpeg(final Duration timeout, final String... args)
      throws IOException, InterruptedException {
    ffmpeg(timeout, false, args);
  }

  /** As above; {@code visitors} says the first input is a file a visitor sent. */
  private void ffmpeg(final Duration timeout, final boolean visitors, final String... args)
      throws IOException, InterruptedException {
    // The first input is the visitor's file wherever there is one: it may open local files and
    // nothing else (no web address, no list of other sources).
    final List<String> command =
        new ArrayList<>(
            List.of(props.ffmpeg(), "-y", "-v", "error", "-protocol_whitelist", PROTOCOLS));
    if (visitors && !props.ffmpegFormats().isBlank()) {
      // And, where the setting names them, only as one of these kinds of file.
      command.addAll(List.of("-format_whitelist", props.ffmpegFormats().strip()));
    }
    command.addAll(List.of(args));
    final Commands.Result result = commands.run(command, timeout);
    if (result.exit() != 0) {
      final String said = result.output().strip();
      throw new IOException(
          "ffmpeg failed ("
              + result.exit()
              + "): "
              + said.substring(Math.max(0, said.length() - 300)));
    }
  }
}
