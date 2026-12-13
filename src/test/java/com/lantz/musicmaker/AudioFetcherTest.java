package com.lantz.musicmaker;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.lantz.musicmaker.TestNet.LOOPBACK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioFetcherTest {

  @TempDir Path tmp;
  private WireMockServer web;
  private Path into;

  /** Lets the stub server's loopback address through, and nothing else that is internal. */
  private final AudioFetcher fetcher = new AudioFetcher(a -> !a.isLoopbackAddress(), 4);

  @BeforeEach
  void start() {
    web = new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    web.start();
    into = tmp.resolve("audio.bin");
  }

  @AfterEach
  void stop() {
    web.stop();
  }

  private String at(final String path) {
    return "http://" + LOOPBACK + ":" + web.port() + path;
  }

  @Test
  void aFileIsDownloadedThroughRedirects() throws Exception {
    web.stubFor(get("/a").willReturn(aResponse().withStatus(302).withHeader("Location", "/b")));
    web.stubFor(
        get("/b")
            .willReturn(aResponse().withStatus(301).withHeader("Location", at("/c/song.mp3"))));
    web.stubFor(get("/c/song.mp3").willReturn(aResponse().withBody(new byte[] {1, 2, 3, 4})));
    final URI from = fetcher.fetch("  " + at("/a") + " ", into);
    assertThat(from).isEqualTo(URI.create(at("/c/song.mp3")));
    assertThat(Files.readAllBytes(into)).containsExactly(1, 2, 3, 4);
  }

  @Test
  void tooManyRedirectsAndARedirectToNowhereAreRefused() {
    for (int i = 0; i <= AudioFetcher.MAX_HOPS; i++) {
      web.stubFor(
          get("/r" + i)
              .willReturn(aResponse().withStatus(302).withHeader("Location", "/r" + (i + 1))));
    }
    web.stubFor(get("/r" + (AudioFetcher.MAX_HOPS + 1)).willReturn(aResponse().withBody("x")));
    assertThatThrownBy(() -> fetcher.fetch(at("/r0"), into))
        .isInstanceOf(AudioFetcher.Refused.class)
        .hasMessageContaining("too many times");
    assertThat(web.findAll(getRequestedFor(urlEqualTo("/r" + (AudioFetcher.MAX_HOPS + 1)))))
        .isEmpty();
    // One hop fewer is fine.
    assertThat(catchRefused("/r1")).isNull();

    web.stubFor(
        get("/ftp")
            .willReturn(aResponse().withStatus(302).withHeader("Location", "ftp://example.com/x")));
    assertThat(catchRefused("/ftp")).contains("isn’t a web link");
    // A 3xx without a Location is not a file.
    web.stubFor(get("/304").willReturn(aResponse().withStatus(304)));
    assertThat(catchRefused("/304")).contains("didn’t answer with a file");
  }

  private String catchRefused(final String path) {
    try {
      fetcher.fetch(at(path), into);
      return null;
    } catch (AudioFetcher.Refused e) {
      return e.getMessage();
    }
  }

  @Test
  void whatIsNotAFileOrIsTooLargeIsRefused() {
    web.stubFor(get("/missing").willReturn(aResponse().withStatus(404)));
    web.stubFor(get("/created").willReturn(aResponse().withStatus(201).withBody("x")));
    web.stubFor(get("/big").willReturn(aResponse().withBody(new byte[] {1, 2, 3, 4, 5})));
    web.stubFor(get("/broken").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    assertThat(catchRefused("/missing")).contains("didn’t answer with a file");
    assertThat(catchRefused("/created")).contains("didn’t answer with a file");
    assertThat(catchRefused("/big")).contains("too large");
    assertThat(catchRefused("/broken")).contains("couldn’t be downloaded");
    // The folder to write into is gone.
    web.stubFor(get("/ok").willReturn(aResponse().withBody("x")));
    assertThatThrownBy(() -> fetcher.fetch(at("/ok"), tmp.resolve("none/audio.bin")))
        .isInstanceOf(AudioFetcher.Refused.class)
        .hasMessageContaining("couldn’t be downloaded");
  }

  @Test
  void onlyPublicWebLinksAreFollowed() {
    final AudioFetcher real = new AudioFetcher();
    for (final String link :
        new String[] {
          "",
          "song.mp3",
          "ftp://example.com/a.mp3",
          "file:///etc/passwd",
          "http:///a",
          "http://exa mple.com/"
        }) {
      assertThatThrownBy(() -> real.fetch(link, into))
          .isInstanceOf(AudioFetcher.Refused.class)
          .hasMessageContaining("isn’t a web link");
    }
    for (final String link :
        new String[] {
          at("/x"), "http://localhost:8080/v1/models", "HTTPS://10.0.0.247/", "http://[::1]/"
        }) {
      assertThatThrownBy(() -> real.fetch(link, into))
          .isInstanceOf(AudioFetcher.Refused.class)
          .hasMessageContaining("public internet");
    }
    assertThatThrownBy(() -> real.fetch("http://no-such-host.invalid/a.mp3", into))
        .isInstanceOf(AudioFetcher.Refused.class)
        .hasMessageContaining("couldn’t be found");
    assertThat(web.getAllServeEvents()).isEmpty();
    assertThat(into).doesNotExist();
  }

  @Test
  void aRedirectToAnInternalAddressIsRefused() {
    // Only the stub's own address is let through: a redirect to another loopback name is not.
    final AudioFetcher strict = new AudioFetcher(a -> !a.getHostAddress().equals(LOOPBACK), 4);
    web.stubFor(
        get("/in")
            .willReturn(
                aResponse().withStatus(302).withHeader("Location", "http://10.0.0.254:6333/")));
    assertThatThrownBy(() -> strict.fetch(at("/in"), into))
        .isInstanceOf(AudioFetcher.Refused.class)
        .hasMessageContaining("public internet");
  }

  @Test
  void internalAddressesAreKnown() throws Exception {
    for (final String internal :
        new String[] {
          "0.0.0.0",
          "127.0.0.1",
          "10.0.0.247",
          "172.16.0.1",
          "192.168.1.1",
          "169.254.169.254",
          "100.64.0.1",
          "100.127.255.255",
          "224.0.0.1",
          "::1",
          "::",
          "fe80::1",
          "fc00::1",
          "fd12::1",
          "ff02::1"
        }) {
      assertThat(AudioFetcher.internal(InetAddress.getByName(internal))).as(internal).isTrue();
    }
    for (final String open :
        new String[] {
          "93.184.216.34",
          "100.63.255.255",
          "100.128.0.1",
          "101.64.0.1",
          "8.8.8.8",
          "2606:4700::1111",
          "fe00::1"
        }) {
      assertThat(AudioFetcher.internal(InetAddress.getByName(open))).as(open).isFalse();
    }
  }

  @Test
  void anInterruptedDownloadIsRefused() {
    web.stubFor(get("/slow").willReturn(aResponse().withFixedDelay(5000).withBody("x")));
    Thread.currentThread().interrupt();
    try {
      assertThat(catchRefused("/slow")).contains("couldn’t be downloaded");
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
  }
}
