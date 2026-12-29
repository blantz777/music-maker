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

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class MediaTest {

  private static final Path FFMPEG = Path.of("/opt/homebrew/bin/ffmpeg");

  private final Commands commands = mock(Commands.class);
  private final Media media = new Media(Songs.props("l", "m", "x"), commands);

  @SuppressWarnings("unchecked")
  private List<String> ran(final Duration timeout) throws Exception {
    final ArgumentCaptor<List<String>> command = ArgumentCaptor.forClass(List.class);
    verify(commands).run(command.capture(), org.mockito.ArgumentMatchers.eq(timeout));
    return command.getValue();
  }

  private void answers(final int exit, final String output) throws Exception {
    when(commands.run(any(), any())).thenReturn(new Commands.Result(exit, output));
  }

  @Test
  void anAudioFilesLengthIsWhatFfprobeSays() throws Exception {
    answers(0, "143.020408\n");
    assertThat(media.seconds(Path.of("/a/song.mp3"))).isEqualTo(143.020408);
    assertThat(ran(Media.QUICK))
        .containsExactly(
            "/opt/homebrew/bin/ffprobe",
            "-v",
            "error",
            "-select_streams",
            "a:0",
            "-show_entries",
            "format=duration",
            "-of",
            "default=nw=1:nk=1",
            "/a/song.mp3");
  }

  @Test
  void aFileWithoutAudioIsAnError() throws Exception {
    for (final Commands.Result bad :
        List.of(
            new Commands.Result(0, "N/A\n"),
            new Commands.Result(0, ""),
            new Commands.Result(0, "0.000000\n"),
            new Commands.Result(1, "12.5\n"))) {
      when(commands.run(any(), any())).thenReturn(bad);
      assertThatThrownBy(() -> media.seconds(Path.of("/a/notes.txt")))
          .isInstanceOf(IOException.class)
          .hasMessage("ffprobe found no audio in notes.txt");
    }
  }

  @Test
  void anyAudioBecomesAnMp3() throws Exception {
    answers(0, "");
    media.writeMp3(Path.of("/a/in.m4a"), Path.of("/a/out.mp3"));
    assertThat(ran(Media.QUICK))
        .containsExactly(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i",
            "/a/in.m4a",
            "-vn",
            "-c:a",
            "libmp3lame",
            "-q:a",
            "2",
            "-f",
            "mp3",
            "/a/out.mp3");
  }

  @Test
  void aRecordingIsWrittenOnlyAsFarAsAsked() throws Exception {
    answers(0, "");
    media.writeMp3(Path.of("/a/in.m4a"), Path.of("/a/out.mp3"), 1201);
    assertThat(ran(Media.QUICK))
        .containsSubsequence("-i", "/a/in.m4a", "-t", "1201", "-vn", "-c:a", "libmp3lame");
  }

  @Test
  void aVisitorsFileIsReadOnlyAsTheKindsTheSettingNames() throws Exception {
    final MusicMakerProperties named = org.mockito.Mockito.mock(MusicMakerProperties.class);
    when(named.ffmpeg()).thenReturn("ffmpeg");
    when(named.ffmpegFormats()).thenReturn(" mp3,wav ");
    final Media strict = new Media(named, commands);
    answers(0, "");
    strict.writeMp3(Path.of("/a/in.m4a"), Path.of("/a/out.mp3"));
    assertThat(ran(Media.QUICK))
        .startsWith(
            "ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-format_whitelist",
            "mp3,wav",
            "-i");
    org.mockito.Mockito.clearInvocations(commands);
    strict.writeJpeg(Path.of("/a/in.heic"), Path.of("/a/out.jpg"), 100);
    assertThat(ran(Media.QUICK)).containsSubsequence("-format_whitelist", "mp3,wav", "-i");
    // Our own files (a kept MP3 and its cover) are read as whatever they are.
    org.mockito.Mockito.clearInvocations(commands);
    strict.withCover(Path.of("/a/a.mp3"), Path.of("/a/a.jpg"), "T", Path.of("/a/o.mp3"));
    assertThat(ran(Media.QUICK)).doesNotContain("-format_whitelist");
    // And with no kinds named, a visitor's file too.
    org.mockito.Mockito.clearInvocations(commands);
    media.writeJpeg(Path.of("/a/in.heic"), Path.of("/a/out.jpg"), 100);
    assertThat(ran(Media.QUICK)).doesNotContain("-format_whitelist");
  }

  @Test
  void aListOfSourcesIsRefusedHoweverItHidesFromTheTextCheck(@TempDir final Path dir)
      throws Exception {
    // One control character in a comment, and the file is "not text"; ffmpeg would read it.
    final Path concat =
        Files.write(
            dir.resolve("a.mp3"), "ffconcat version 1.0\n#\u0001\nfile x.mp3\n".getBytes(UTF_8));
    final Path playlist =
        Files.write(dir.resolve("b.mp3"), "\uFEFF \n#EXTM3U\n#\u0001\nx.ts\n".getBytes(UTF_8));
    final Path manifest =
        Files.write(
            dir.resolve("c.jpg"), "\t<?xml version=\"1.0\"?><MPD>\u007F</MPD>".getBytes(UTF_8));
    final Path wide = Files.write(dir.resolve("d"), new byte[] {0, '<', 0, 'M', 0, 'P', 0, 'D'});
    for (final Path file : List.of(concat, playlist, manifest, wide)) {
      assertThat(Media.text(file)).isFalse();
      assertThat(Media.script(file)).isTrue();
    }
    assertThatThrownBy(() -> media.writeMp3(concat, dir.resolve("out.mp3")))
        .isInstanceOf(IOException.class)
        .hasMessage("a.mp3 is a list of sources, not a recording or picture");
    assertThatThrownBy(() -> media.writeJpeg(manifest, dir.resolve("out.jpg"), 100))
        .isInstanceOf(IOException.class)
        .hasMessage("c.jpg is a list of sources, not a recording or picture");
    org.mockito.Mockito.verifyNoInteractions(commands);
    // What recordings and pictures begin with is none of it: MP3, JPEG, PNG, a short file, an
    // empty one, one that is not there, and a byte order mark before nothing at all.
    final byte[][] fine = {
      {'I', 'D', '3', 4, 0},
      {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0},
      {(byte) 0x89, 'P', 'N', 'G'},
      {(byte) 0xEF, 'x'},
      {(byte) 0xEF, (byte) 0xBB},
      {(byte) 0xEF, 0, 0, 'x'},
      {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
      {}
    };
    for (final byte[] head : fine) {
      assertThat(Media.script(Files.write(dir.resolve("f"), head))).isFalse();
    }
    assertThat(Media.script(dir.resolve("missing"))).isFalse();
  }

  @Test
  void anyPictureBecomesAJpegOfLimitedSize() throws Exception {
    answers(0, "");
    media.writeJpeg(Path.of("/a/in.png"), Path.of("/a/out.jpg"), 1920);
    assertThat(ran(Media.QUICK))
        .containsExactly(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i",
            "/a/in.png",
            "-vf",
            "scale='min(1920,iw)':'min(1920,ih)':force_original_aspect_ratio=decrease",
            "-frames:v",
            "1",
            "-q:v",
            "3",
            "-f",
            "mjpeg",
            "/a/out.jpg");
  }

  @Test
  @SuppressWarnings("unchecked")
  void aPictureFfmpegJoinsFromTilesIsAskedForByName() throws Exception {
    when(commands.run(any(), any()))
        .thenReturn(new Commands.Result(234, "Simple and complex filtering cannot be used"))
        .thenReturn(new Commands.Result(0, ""));
    media.writeJpeg(Path.of("/a/in.heic"), Path.of("/a/out.jpg"), 1920);
    final ArgumentCaptor<List<String>> command = ArgumentCaptor.forClass(List.class);
    verify(commands, org.mockito.Mockito.times(2))
        .run(command.capture(), org.mockito.ArgumentMatchers.eq(Media.QUICK));
    assertThat(command.getAllValues().get(1))
        .containsExactly(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i",
            "/a/in.heic",
            "-filter_complex",
            "[0:g:0]scale='min(1920,iw)':'min(1920,ih)':force_original_aspect_ratio=decrease[o]",
            "-map",
            "[o]",
            "-frames:v",
            "1",
            "-q:v",
            "3",
            "-f",
            "mjpeg",
            "/a/out.jpg");
  }

  @Test
  void aPictureThatCantBeReadEitherWaySaysWhyTheFirstTime() throws Exception {
    when(commands.run(any(), any()))
        .thenReturn(new Commands.Result(1, "not a picture"))
        .thenReturn(new Commands.Result(1, "matches no streams"));
    assertThatThrownBy(() -> media.writeJpeg(Path.of("/a/in.txt"), Path.of("/a/out.jpg"), 1920))
        .isInstanceOf(IOException.class)
        .hasMessage("ffmpeg failed (1): not a picture")
        .satisfies(
            e ->
                assertThat(e.getSuppressed())
                    .singleElement()
                    .extracting(Throwable::getMessage)
                    .isEqualTo("ffmpeg failed (1): matches no streams"));
  }

  @Test
  void aCoverIsSetIntoACopyOfTheMp3() throws Exception {
    answers(0, "");
    media.withCover(Path.of("/a/s.mp3"), Path.of("/a/c.jpg"), "Dana's Day", Path.of("/a/o.mp3"));
    assertThat(ran(Media.QUICK))
        .containsExactly(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i",
            "/a/s.mp3",
            "-i",
            "/a/c.jpg",
            "-map",
            "0:a",
            "-map",
            "1:v",
            "-c",
            "copy",
            "-id3v2_version",
            "3",
            "-metadata",
            "title=Dana's Day",
            "-metadata:s:v",
            "comment=Cover (front)",
            "-disposition:v",
            "attached_pic",
            "-f",
            "mp3",
            "/a/o.mp3");
  }

  @Test
  void aFailedFfmpegSaysWhyWithTheEndOfItsOutput() throws Exception {
    answers(1, "x".repeat(400) + " Invalid data found \n");
    assertThatThrownBy(() -> media.writeMp3(Path.of("/a/in"), Path.of("/a/out")))
        .isInstanceOf(IOException.class)
        .hasMessage("ffmpeg failed (1): " + "x".repeat(281) + " Invalid data found");
    answers(2, "short");
    assertThatThrownBy(() -> media.writeMp3(Path.of("/a/in"), Path.of("/a/out")))
        .hasMessage("ffmpeg failed (2): short");
  }

  @Test
  void onePictureIsFittedOverABlurredFillAndZoomed() {
    assertThat(Media.picture(0, 10, 0))
        .isEqualTo(
            "[0:v]split[a0][b0];"
                + "[a0]scale=1280:720:force_original_aspect_ratio=increase,crop=1280:720,"
                + "boxblur=20:2[bg0];"
                + "[b0]scale=1280:720:force_original_aspect_ratio=decrease[fg0];"
                + "[bg0][fg0]overlay=(W-w)/2:(H-h)/2,scale=2560:1440,"
                + "zoompan=z='1+0.10*on/250':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)'"
                + ":d=250:s=1280x720:fps=25,setsar=1,format=yuv420p[v0];");
    // Odd pictures zoom out, and a part of a frame counts as a frame.
    assertThat(Media.picture(3, 10.01, 1))
        .startsWith("[3:v]split[a3][b3];")
        .contains("zoompan=z='1.10-0.10*on/251':")
        .contains(":d=251:")
        .endsWith("[v3];");
    assertThat(Media.picture(2, 4, 0)).contains("z='1+0.10*on/100'");
    assertThat(Media.picture(1, 4, 2))
        .contains("zoompan=z='1.10':x='(iw-iw/zoom)*on/100':y='ih/2-(ih/zoom/2)':d=100");
    assertThat(Media.picture(1, 4, 3)).contains("z='1.10':x='(iw-iw/zoom)*(1-on/100)':y=");
  }

  @Test
  void theVideoFadesEachPictureIntoTheNextOverTheAudio() throws Exception {
    answers(0, "");
    final List<Path> slides = List.of(Path.of("/s/0.jpg"), Path.of("/s/1.jpg"));
    media.video(slides, Timeline.of(28, 2), Path.of("/s/audio.mp3"), Path.of("/s/out.mp4"));
    final List<String> command = ran(Media.SLOW);
    // 2 pictures over 28 s: two rounds, 4 segments of 7.75 s, each starting 6.75 s after the last.
    assertThat(command.subList(0, 16))
        .containsExactly(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i",
            "/s/0.jpg",
            "-i",
            "/s/1.jpg",
            "-i",
            "/s/0.jpg",
            "-i",
            "/s/1.jpg",
            "-i",
            "/s/audio.mp3");
    assertThat(command.get(16)).isEqualTo("-filter_complex");
    assertThat(command.get(17))
        .isEqualTo(
            Media.picture(0, 7.75, 0)
                + Media.picture(1, 7.75, 1)
                + "[v0][v1]xfade=transition=fade:duration=1.000:offset=6.750[x1];"
                + Media.picture(2, 7.75, 3)
                + "[x1][v2]xfade=transition=fade:duration=1.000:offset=13.500[x2];"
                + Media.picture(3, 7.75, 0)
                + "[x2][v3]xfade=transition=fade:duration=1.000:offset=20.250[x3]");
    assertThat(command.subList(18, command.size()))
        .containsExactly(
            "-map",
            "[x3]",
            "-map",
            "4:a",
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
            "28.000",
            "-movflags",
            "+faststart",
            "-f",
            "mp4",
            "/s/out.mp4");
  }

  @Test
  void aVideoOfOnePictureHasNoFade() throws Exception {
    answers(0, "");
    media.video(
        List.of(Path.of("/s/0.jpg")), Timeline.of(5, 1), Path.of("/s/a.mp3"), Path.of("/s/o.mp4"));
    final List<String> command = ran(Media.SLOW);
    assertThat(command.get(11)).isEqualTo(Media.picture(0, 5, 0).replaceAll(";$", ""));
    assertThat(command).containsSequence("-map", "[v0]", "-map", "1:a").contains("5.000");
  }

  /** The real programs, where they are installed (the Macs the service and CI run on). */
  @Test
  void theRealFfmpegMakesAPlayableVideo(@TempDir final Path dir) throws Exception {
    assumeTrue(Files.isExecutable(FFMPEG), "no ffmpeg here");
    final Commands real = new Commands();
    final Media live = new Media(Songs.props("l", "m", "x"), real);
    final Path wav = dir.resolve("tone.wav");
    final Path png = dir.resolve("tall.png");
    run(real, "-f", "lavfi", "-i", "sine=frequency=440:duration=3", wav.toString());
    run(real, "-f", "lavfi", "-i", "color=c=red:s=600x2400", "-frames:v", "1", png.toString());

    final Path mp3 = dir.resolve("tone.mp3");
    live.writeMp3(wav, mp3);
    assertThat(live.seconds(mp3)).isCloseTo(3.0, within(0.2));
    assertThatThrownBy(() -> live.seconds(png)).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> live.writeMp3(dir.resolve("missing.wav"), dir.resolve("x.mp3")))
        .isInstanceOf(IOException.class)
        .hasMessageStartingWith("ffmpeg failed (");

    final Path jpeg = dir.resolve("tall.jpg");
    live.writeJpeg(png, jpeg, 1200);
    assertThat(probe(real, jpeg, "width,height")).isEqualTo("300\n1200");

    // An iPhone-style photo, where macOS can make one: a grid of tiles, here lying on its side.
    final Path sips = Path.of("/usr/bin/sips");
    if (Files.isExecutable(sips)) {
      final Path heic = dir.resolve("tall.heic");
      real.run(
          List.of(
              sips.toString(), "-s", "format", "heic", png.toString(), "--out", heic.toString()),
          Duration.ofMinutes(1));
      final Path fromHeic = dir.resolve("heic.jpg");
      live.writeJpeg(heic, fromHeic, 1200);
      assertThat(probe(real, fromHeic, "width,height")).isEqualTo("300\n1200");
    }
    assertThatThrownBy(() -> live.writeJpeg(mp3, dir.resolve("no.jpg"), 1200))
        .isInstanceOf(IOException.class);

    final Path covered = dir.resolve("covered.mp3");
    live.withCover(mp3, jpeg, "Tone", covered);
    assertThat(probe(real, covered, "codec_name")).isEqualTo("mjpeg");
    assertThat(live.seconds(covered)).isCloseTo(3.0, within(0.2));

    final Path mp4 = dir.resolve("show.mp4");
    live.video(List.of(jpeg, jpeg), Timeline.of(3, 2), mp3, mp4);
    assertThat(probe(real, mp4, "codec_name,width,height")).isEqualTo("h264\n1280\n720");
    assertThat(live.seconds(mp4)).isCloseTo(3.0, within(0.2));
  }

  private static void run(final Commands commands, final String... args) throws Exception {
    final List<String> command =
        new java.util.ArrayList<>(List.of(FFMPEG.toString(), "-y", "-v", "error"));
    command.addAll(List.of(args));
    assertThat(commands.run(command, Duration.ofMinutes(1)).exit()).isZero();
  }

  private static String probe(final Commands commands, final Path file, final String entries)
      throws Exception {
    return commands
        .run(
            List.of(
                "/opt/homebrew/bin/ffprobe",
                "-v",
                "error",
                "-select_streams",
                "v:0",
                "-show_entries",
                "stream=" + entries,
                "-of",
                "default=nw=1:nk=1",
                file.toString()),
            Duration.ofMinutes(1))
        .output()
        .strip();
  }

  @Test
  void aTextFileIsNeverARecordingOrAPicture(@TempDir final Path dir) throws Exception {
    // A playlist is text, and to ffmpeg a list of other files and addresses to read instead.
    final Path playlist =
        Files.writeString(dir.resolve("a.mp3"), "#EXTM3U\n#EXTINF:1,\n/etc/passwd\n");
    final Path concat =
        Files.writeString(dir.resolve("b.jpg"), "ffconcat version 1.0\r\nfile\t'/etc/hosts'\n");
    final Path accented = Files.writeString(dir.resolve("c.m3u8"), "\uFEFF#EXTM3U\ncaf\u00e9.ts\n");
    assertThat(Media.text(playlist)).isTrue();
    assertThat(Media.text(concat)).isTrue();
    assertThat(Media.text(accented)).isTrue();
    assertThatThrownBy(() -> media.writeMp3(playlist, dir.resolve("out.mp3")))
        .isInstanceOf(IOException.class)
        .hasMessage("a.mp3 is text, not a recording or picture");
    assertThatThrownBy(() -> media.writeJpeg(concat, dir.resolve("out.jpg"), 100))
        .isInstanceOf(IOException.class)
        .hasMessage("b.jpg is text, not a recording or picture");
    org.mockito.Mockito.verifyNoInteractions(commands);
  }

  @Test
  void aFileWithAControlCharacterInItsHeadIsNotText(@TempDir final Path dir) throws Exception {
    // An MP3's tag, a JPEG, a delete character, a lone escape: each has a byte no text has.
    final byte[][] heads = {
      {'I', 'D', '3', 3, 0, 0},
      {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x1F},
      {'a', 0x7F},
      {0x1B},
      {'a', 0x08},
      {'a', 0x0B}
    };
    for (final byte[] head : heads) {
      assertThat(Media.text(Files.write(dir.resolve("f"), head))).isFalse();
    }
    // Only the head is looked at: text that long is text whatever follows.
    final byte[] longText = new byte[Media.HEAD + 1];
    java.util.Arrays.fill(longText, (byte) 'a');
    longText[Media.HEAD] = 0;
    assertThat(Media.text(Files.write(dir.resolve("f"), longText))).isTrue();
    longText[Media.HEAD - 1] = 0;
    assertThat(Media.text(Files.write(dir.resolve("f"), longText))).isFalse();
    // The edges of what counts: a space and a tilde are text, as are tab, line feed and return.
    assertThat(Media.text(Files.write(dir.resolve("f"), new byte[] {' ', '~', 9, 10, 13})))
        .isTrue();
    // Nothing to go by: ffmpeg is left to say what is wrong.
    assertThat(Media.text(Files.write(dir.resolve("f"), new byte[0]))).isFalse();
    assertThat(Media.text(dir.resolve("missing"))).isFalse();
  }

  @Test
  void ffmpegMayOpenOnlyLocalFilesForItsFirstInput() throws Exception {
    answers(0, "");
    media.writeMp3(Path.of("/a/in.m4a"), Path.of("/a/out.mp3"));
    assertThat(ran(Media.QUICK))
        .startsWith(
            "/opt/homebrew/bin/ffmpeg",
            "-y",
            "-v",
            "error",
            "-protocol_whitelist",
            "file,pipe",
            "-i");
  }
}
