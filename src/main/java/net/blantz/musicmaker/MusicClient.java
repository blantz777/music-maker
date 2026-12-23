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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Has the router play a song: {@code POST /v1/audio/music} with the style and the lyrics, answered
 * with the MP3 once the song is made, a minute or two later. The router has ACE-Step on the 64 GB
 * Studio make it and moves a chat model out of that machine's memory meanwhile.
 */
@Service
public class MusicClient {

  private final MusicMakerProperties props;
  private final ObjectMapper mapper;
  private final HttpClient http;

  /**
   * Creates the client.
   *
   * @param props where the router's music endpoint is
   * @param mapper the shared Jackson mapper
   */
  @Autowired
  public MusicClient(final MusicMakerProperties props, final ObjectMapper mapper) {
    this.props = props;
    this.mapper = mapper;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
  }

  /**
   * Plays a song.
   *
   * @param style comma-separated style tags
   * @param lyrics the lyrics as sung, with section tags
   * @param seconds how long the song should be
   * @param bpm beats per minute, or 0 to leave it to the model
   * @return the song as MP3
   * @throws IOException if the router can't be reached, has no song, or takes too long
   * @throws InterruptedException if the wait is interrupted
   */
  public byte[] compose(final String style, final String lyrics, final int seconds, final int bpm)
      throws IOException, InterruptedException {
    final ObjectNode song =
        mapper
            .createObjectNode()
            .put("prompt", style)
            .put("lyrics", lyrics)
            .put("duration", seconds)
            .put("format", "mp3");
    if (bpm > 0) song.put("bpm", bpm);
    final HttpResponse<byte[]> res =
        http.send(
            HttpRequest.newBuilder(URI.create(props.musicUrl()))
                .timeout(Duration.ofSeconds(props.musicTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(song)))
                .build(),
            HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() != 200) {
      throw new IOException("music error: HTTP " + res.statusCode() + " from the router");
    }
    if (res.body().length == 0) throw new IOException("music error: no audio");
    return res.body();
  }
}
