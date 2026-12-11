package com.lantz.musicmaker;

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
            "voices");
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
}
