package com.lantz.musicmaker;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Service;

/**
 * Has the router paint a picture: {@code POST /v1/images/art} with what to paint, answered with the
 * PNG once it is made. A slide (Z-Image Turbo) takes under a minute; a cover (Qwen-Image, which
 * letters the title properly) takes four to five. The art server behind the router paints one
 * picture at a time, so a picture may wait for the ones asked for before it.
 */
@Service
public class ArtClient {

  /** What kind of picture, which decides the model. */
  public enum Kind {
    /** A slideshow picture, 16:9. */
    SLIDE("slide", 1280, 720),
    /** A song's cover, square, with its title lettered on it. */
    COVER("cover", 1024, 1024);

    private final String id;
    private final int width;
    private final int height;

    Kind(final String id, final int width, final int height) {
      this.id = id;
      this.width = width;
      this.height = height;
    }
  }

  private final MusicMakerProperties props;
  private final ObjectMapper mapper;
  private final HttpClient http;

  /**
   * Creates the client.
   *
   * @param props where the router's art endpoint is
   * @param mapper the shared Jackson mapper
   */
  public ArtClient(final MusicMakerProperties props, final ObjectMapper mapper) {
    this.props = props;
    this.mapper = mapper;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
  }

  /**
   * Paints a picture.
   *
   * @param kind a slide or a cover
   * @param prompt what it shows
   * @return the picture as PNG
   * @throws IOException if the router can't be reached, has no picture, or takes too long
   * @throws InterruptedException if the wait is interrupted
   */
  public byte[] paint(final Kind kind, final String prompt)
      throws IOException, InterruptedException {
    final String body =
        mapper.writeValueAsString(
            mapper
                .createObjectNode()
                .put("kind", kind.id)
                .put("prompt", prompt)
                .put("width", kind.width)
                .put("height", kind.height));
    final HttpResponse<byte[]> res =
        http.send(
            HttpRequest.newBuilder(URI.create(props.artUrl()))
                .timeout(Duration.ofSeconds(props.artTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() != 200) {
      throw new IOException("art error: HTTP " + res.statusCode() + " from the router");
    }
    if (res.body().length == 0) throw new IOException("art error: no picture");
    return res.body();
  }
}
