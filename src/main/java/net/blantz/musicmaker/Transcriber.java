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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Hears the words in a recording: the cluster's Whisper speech-to-text server ({@code
 * music-maker.whisper-url}, the server on studio3, cluster-build ops/whisper) reads an audio file
 * and answers its words as text. A slideshow painted for an uploaded recording is planned from
 * them.
 *
 * <p>The server's voice filter stays off: it takes singing over music for silence and drops a
 * song's lyrics. Without it a recording with no words at all can come back as a few made-up ones.
 */
@Service
public class Transcriber {

  private static final String ASR = "/asr?task=transcribe&encode=true&output=txt&vad_filter=false";

  private final MusicMakerProperties props;
  private final HttpClient http;

  /**
   * Creates the client.
   *
   * @param props where the Whisper server is
   */
  public Transcriber(final MusicMakerProperties props) {
    this.props = props;
    // HTTP/1.1: the ASR web service (uvicorn) knows nothing of the default h2c upgrade.
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
  }

  /**
   * Hears a recording.
   *
   * @param audio the audio file
   * @return its words, stripped; empty when none were heard
   * @throws IOException if the file can't be read or the server refuses, fails or can't be reached
   * @throws InterruptedException if interrupted while waiting
   */
  public String words(final Path audio) throws IOException, InterruptedException {
    final String boundary = "MusicMaker" + UUID.randomUUID().toString().replace("-", "");
    final String head =
        "--"
            + boundary
            + "\r\nContent-Disposition: form-data; name=\"audio_file\"; filename=\"audio.mp3\""
            + "\r\nContent-Type: application/octet-stream\r\n\r\n";
    // The recording is sent from its file, not from a copy of it in memory.
    final HttpRequest.BodyPublisher body =
        HttpRequest.BodyPublishers.concat(
            HttpRequest.BodyPublishers.ofString(head, StandardCharsets.UTF_8),
            HttpRequest.BodyPublishers.ofFile(audio),
            HttpRequest.BodyPublishers.ofString(
                "\r\n--" + boundary + "--\r\n", StandardCharsets.UTF_8));
    final HttpResponse<String> res =
        http.send(
            HttpRequest.newBuilder(URI.create(props.whisperUrl() + ASR))
                .timeout(Duration.ofSeconds(props.whisperTimeoutSeconds()))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(body)
                .build(),
            HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) {
      throw new IOException("whisper error: HTTP " + res.statusCode());
    }
    return res.body().strip();
  }
}
