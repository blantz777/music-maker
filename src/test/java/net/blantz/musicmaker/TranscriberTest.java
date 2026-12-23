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

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static net.blantz.appcommons.testing.TestNet.LOOPBACK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TranscriberTest {

  @TempDir Path dir;
  private WireMockServer wireMock;
  private Transcriber transcriber;
  private Path audio;

  @BeforeEach
  void setUp() throws IOException {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    transcriber =
        new Transcriber(
            Songs.props("l", "m", "a", "x", "http://" + LOOPBACK + ":" + wireMock.port()));
    audio = Files.write(dir.resolve("audio.mp3"), new byte[] {'I', 'D', '3'});
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  @Test
  void theRecordingIsSentWholeWithTheVoiceFilterOffAndItsWordsComeBackStripped() throws Exception {
    wireMock.stubFor(post(urlPathEqualTo("/asr")).willReturn(ok(" We grew up in Ohio\n\n")));
    assertThat(transcriber.words(audio)).isEqualTo("We grew up in Ohio");
    wireMock.verify(
        postRequestedFor(urlPathEqualTo("/asr"))
            .withQueryParam("task", equalTo("transcribe"))
            .withQueryParam("encode", equalTo("true"))
            .withQueryParam("output", equalTo("txt"))
            .withQueryParam("vad_filter", equalTo("false"))
            .withoutHeader("Upgrade")
            .withHeader("Content-Type", matching("multipart/form-data; boundary=MusicMaker\\w+"))
            .withRequestBodyPart(
                aMultipart()
                    .withName("audio_file")
                    .withHeader("Content-Type", equalTo("application/octet-stream"))
                    .withBody(binaryEqualTo(new byte[] {'I', 'D', '3'}))
                    .build()));
  }

  @Test
  void anAnswerThatIsNotOkIsAnError() {
    wireMock.stubFor(post(urlPathEqualTo("/asr")).willReturn(aResponse().withStatus(201)));
    assertThatThrownBy(() -> transcriber.words(audio))
        .isInstanceOf(IOException.class)
        .hasMessage("whisper error: HTTP 201");
  }

  @Test
  void aServerThatTakesTooLongIsAnError() {
    wireMock.stubFor(post(urlPathEqualTo("/asr")).willReturn(ok("x").withFixedDelay(4000)));
    assertThatThrownBy(() -> transcriber.words(audio)).isInstanceOf(IOException.class);
  }

  @Test
  void aRecordingThatIsMissingIsAnError() {
    assertThatThrownBy(() -> transcriber.words(dir.resolve("none.mp3")))
        .isInstanceOf(IOException.class);
    wireMock.verify(0, postRequestedFor(urlPathEqualTo("/asr")));
  }
}
