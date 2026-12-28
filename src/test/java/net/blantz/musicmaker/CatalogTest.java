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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CatalogTest {

  @Test
  void choicesListEveryKind() {
    assertThat(Catalog.choices())
        .containsOnlyKeys(
            "occasions",
            "relationships",
            "styles",
            "tones",
            "teasings",
            "tempos",
            "lengths",
            "voices",
            "feelings");
    assertThat(Catalog.choices().get("feelings")).isSameAs(Catalog.FEELINGS);
    assertThat(Catalog.choices().get("styles")).isSameAs(Catalog.STYLES);
  }

  @Test
  void knownIdsAreFound() {
    assertThat(Catalog.style("country"))
        .get()
        .extracting(Catalog.Style::label)
        .isEqualTo("Country");
    assertThat(Catalog.tone("roast").label()).isEqualTo("Playful roast");
    assertThat(Catalog.tempo("slow").bpm()).isEqualTo(72);
    assertThat(Catalog.length("full").structure()).contains("[Bridge]");
    assertThat(Catalog.voice("male").tags()).isEqualTo("male vocal");
  }

  @Test
  void unknownIdsFallBack() {
    assertThat(Catalog.style("sea shanty")).isEmpty();
    assertThat(Catalog.tone("").id()).isEqualTo("heartfelt");
    assertThat(Catalog.teasing("roast").label()).isEqualTo("No mercy");
    assertThat(Catalog.teasing("").id()).isEqualTo("none");
    assertThat(Catalog.tempo("").bpm()).isZero();
    assertThat(Catalog.length("").id()).isEqualTo("short");
    assertThat(Catalog.voice("").id()).isEqualTo("female");
  }

  @Test
  void aLengthSaysHowLongAnInstrumentalIs() {
    assertThat(Catalog.LENGTHS.stream().map(Catalog.Length::seconds)).containsExactly(60, 120, 180);
  }
}
