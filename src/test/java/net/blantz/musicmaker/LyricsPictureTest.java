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
import static org.assertj.core.api.Assertions.within;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.ToDoubleFunction;
import javax.imageio.ImageIO;
import net.blantz.musicmaker.LyricsPicture.Kind;
import net.blantz.musicmaker.LyricsPicture.Placed;
import net.blantz.musicmaker.LyricsPicture.Turned;
import org.junit.jupiter.api.Test;

class LyricsPictureTest {

  /** A face whose every letter is half the type size wide. */
  private static final ToDoubleFunction<String> HALF = LyricsPictureTest::half;

  private static double half(final String text) {
    return text.length() * 0.5;
  }

  private static final String SONG =
      "[Verse 1]\nDana you are the morning light\nYou make the coffee taste like gold\n\n"
          + "[Chorus]\nOh Dana, happy birthday to you\nWe sing it loud, we sing it true\n";

  private static BufferedImage read(final byte[] png) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(png));
  }

  private static boolean red(final int rgb) {
    return (rgb >> 16 & 0xFF) > 0x90 && (rgb >> 8 & 0xFF) < 0x50 && (rgb & 0xFF) < 0x58;
  }

  private static boolean dark(final int rgb) {
    return (rgb >> 16 & 0xFF) < 0x60 && (rgb >> 8 & 0xFF) < 0x60 && (rgb & 0xFF) < 0x60;
  }

  /** The smallest rectangle round a part's pixels of one sort; empty if there are none. */
  private static Rectangle box(
      final BufferedImage sheet, final Rectangle part, final IntPredicate sort) {
    final Rectangle box = new Rectangle();
    boolean any = false;
    for (int y = part.y; y < part.y + part.height; y++) {
      for (int x = part.x; x < part.x + part.width; x++) {
        if (!sort.test(sheet.getRGB(x, y) & 0xFFFFFF)) continue;
        if (any) box.add(x, y);
        else box.setBounds(x, y, 0, 0);
        any = true;
      }
    }
    return box;
  }

  private static int count(
      final BufferedImage sheet, final Rectangle part, final IntPredicate sort) {
    int count = 0;
    for (int y = part.y; y < part.y + part.height; y++) {
      for (int x = part.x; x < part.x + part.width; x++) {
        if (sort.test(sheet.getRGB(x, y) & 0xFFFFFF)) count++;
      }
    }
    return count;
  }

  @Test
  void theWordsAreTheLyricsWithoutTheirHeadings() {
    assertThat(LyricsPicture.words("[Verse 1]\nHi  Dana\r\n\n  [Chorus]\n  Oh my \n"))
        .containsExactly("Hi", "Dana", "Oh", "my");
    assertThat(LyricsPicture.words("")).isEmpty();
    assertThat(LyricsPicture.words("One")).containsExactly("One");
  }

  @Test
  void aRowsStretchesLieInsideTheShapeAtItsTopAndFootLessTheInset() {
    final Shape box = new Rectangle2D.Double(100, 0, 200, 50);
    assertThat(LyricsPicture.spans(box, 10, 20, 5)).containsExactly(new double[] {105, 295});
    assertThat(LyricsPicture.spans(box, 0, 49, 0)).containsExactly(new double[] {100, 300});
    // Outside at the top or at the foot: no stretch.
    assertThat(LyricsPicture.spans(box, -1, 20, 5)).isEmpty();
    assertThat(LyricsPicture.spans(box, 10, 50, 5)).isEmpty();
    // A stretch must be longer than its two insets.
    assertThat(LyricsPicture.spans(box, 10, 20, 100)).isEmpty();
    assertThat(LyricsPicture.spans(box, 10, 20, 99.5)).containsExactly(new double[] {199.5, 200.5});
    // Two parts side by side give two stretches; left of zero counts too.
    final Area two = new Area(new Rectangle2D.Double(-40, 0, 30, 50));
    two.add(new Area(new Rectangle2D.Double(20, 0, 60, 50)));
    assertThat(LyricsPicture.spans(two, 10, 20, 2))
        .containsExactly(new double[] {-38, -12}, new double[] {22, 78});
    // Where the parts differ in height, only what both the top and the foot are inside.
    final Area steps = new Area(new Rectangle2D.Double(0, 0, 50, 100));
    steps.add(new Area(new Rectangle2D.Double(50, 40, 50, 60)));
    assertThat(LyricsPicture.spans(steps, 10, 60, 0)).containsExactly(new double[] {0, 50});
    assertThat(LyricsPicture.spans(steps, 50, 60, 0)).containsExactly(new double[] {0, 100});
  }

  @Test
  void wordsFillARowSpreadAndCentredThenTheNext() {
    // Size 20: a letter 10 wide, a space 10, a row 22.4 high, 7 kept clear at each end.
    final Shape box = new Rectangle2D.Double(0, 0, 200, 50);
    final List<Placed> placed =
        LyricsPicture.fill(box, List.of("AAAA", "BB", "CCCCCC", "DDDD", "EE"), 20, HALF);
    // Row 1 holds 140 of 186 with two gaps: stretched to three spaces each, then centred.
    assertThat(placed)
        .containsExactly(
            new Placed("AAAA", 10, 16.4),
            new Placed("BB", 80, 16.4),
            new Placed("CCCCCC", 130, 16.4),
            new Placed("DDDD", 55, 22.4 + 16.4),
            new Placed("EE", 125, 22.4 + 16.4));
    assertThat(LyricsPicture.LEADING).isEqualTo(1.12);
    assertThat(LyricsPicture.BASELINE).isEqualTo(0.82);
    assertThat(LyricsPicture.INSET).isEqualTo(0.35);
    assertThat(LyricsPicture.STRETCH).isEqualTo(3.0);
  }

  @Test
  void aNearlyFullRowIsSpreadToItsEndsAndAWordAloneIsCentred() {
    final Shape box = new Rectangle2D.Double(0, 0, 200, 50);
    // 80 + 10 + 90 of 186: the gap grows by the 6 left over.
    assertThat(LyricsPicture.fill(box, List.of("AAAAAAAA", "BBBBBBBBB", "CCCC"), 20, HALF))
        .containsExactly(
            new Placed("AAAAAAAA", 7, 16.4),
            new Placed("BBBBBBBBB", 103, 16.4),
            new Placed("CCCC", 80, 38.8));
    // Two gaps share the 6 left over: 3 each.
    assertThat(LyricsPicture.fill(box, List.of("AAAAAA", "BBBBB", "CCCCC"), 20, HALF))
        .containsExactly(
            new Placed("AAAAAA", 7, 16.4),
            new Placed("BBBBB", 80, 16.4),
            new Placed("CCCCC", 143, 16.4));
    // A word exactly as long as the room fits it; one letter more does not fit anywhere.
    final Shape wide = new Rectangle2D.Double(0, 0, 214, 50);
    final String twenty = "A".repeat(20);
    assertThat(LyricsPicture.fill(wide, List.of(twenty), 20, HALF))
        .containsExactly(new Placed(twenty, 7, 16.4));
    assertThat(LyricsPicture.fill(wide, List.of(twenty + "A", "B"), 20, HALF)).isEmpty();
    // More words than the shape holds: those that found room, in order.
    assertThat(
            LyricsPicture.fill(
                box, List.of("AAAAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBBBB", "CC", "DD"), 20, HALF))
        .extracting(Placed::text)
        .containsExactly("AAAAAAAAAAAAAAAAAA", "BBBBBBBBBBBBBBBBBB");
    // A shape not starting at the top or the left.
    assertThat(
            LyricsPicture.fill(new Rectangle2D.Double(300, 100, 200, 30), List.of("AB"), 20, HALF))
        .containsExactly(new Placed("AB", 390, 116.4));
    // A shape lower than one row holds nothing.
    assertThat(LyricsPicture.fill(new Rectangle2D.Double(0, 0, 200, 22), List.of("A"), 20, HALF))
        .isEmpty();
  }

  @Test
  void theTypeIsAsLargeAsLetsEveryWordIn() {
    final Shape box = new Rectangle2D.Double(0, 0, 400, 300);
    final List<String> words = new ArrayList<>();
    for (int i = 0; i < 40; i++) words.add("word");
    final double size = LyricsPicture.fit(box, words, HALF);
    assertThat(size).isBetween(20.0, 60.0);
    assertThat(LyricsPicture.fill(box, words, size, HALF)).hasSize(40);
    assertThat(LyricsPicture.fill(box, words, size + 0.02, HALF).size()).isLessThan(40);
    // Nothing fits: the smallest. Everything fits: the largest.
    assertThat(LyricsPicture.fit(new Rectangle2D.Double(0, 0, 5, 5), words, HALF)).isEqualTo(8.0);
    assertThat(LyricsPicture.fit(new Rectangle2D.Double(0, 0, 9000, 9000), List.of("a"), HALF))
        .isBetween(219.99, 220.0);
    assertThat(LyricsPicture.SMALLEST).isEqualTo(8.0);
    assertThat(LyricsPicture.LARGEST).isEqualTo(220.0);
  }

  @Test
  void theHeartIsAsWideAsTheSheetLessItsMarginsWithItsTopAMarginDown() {
    final Shape heart = LyricsPicture.heartShape(1600, 80);
    final Rectangle2D bounds = heart.getBounds2D();
    assertThat(bounds.getMinX()).isCloseTo(80, within(0.01));
    assertThat(bounds.getMaxX()).isCloseTo(1520, within(0.01));
    assertThat(bounds.getMinY()).isCloseTo(80, within(0.01));
    // 32 units wide; from the lobes' tops near -11.94 down to the tip at 17.
    assertThat(bounds.getMaxY()).isCloseTo(80 + 1440 * 28.94 / 32, within(1.0));
    // The lobes, the notch between them, the tip, and the room beside the tip.
    assertThat(heart.contains(440, 300)).isTrue();
    assertThat(heart.contains(1160, 300)).isTrue();
    assertThat(heart.contains(800, 90)).isFalse();
    assertThat(heart.contains(800, 80 + 1440 * 7.0 / 32 + 10)).isTrue();
    assertThat(heart.contains(800, 80 + 1440 * 7.0 / 32 - 10)).isFalse();
    assertThat(heart.contains(800, bounds.getMaxY() - 5)).isTrue();
    assertThat(heart.contains(300, bounds.getMaxY() - 5)).isFalse();
    assertThat(heart.contains(90, 1200)).isFalse();
    // Another sheet, another size.
    final Rectangle2D small = LyricsPicture.heartShape(400, 50).getBounds2D();
    assertThat(small.getMinX()).isCloseTo(50, within(0.01));
    assertThat(small.getWidth()).isCloseTo(300, within(0.01));
    assertThat(small.getMinY()).isCloseTo(50, within(0.01));
  }

  @Test
  void theSpiralsTypeJustFillsTheRingBetweenTheRimAndTheLabel() {
    for (final double unit : new double[] {30, 400, 1200}) {
      final double size = LyricsPicture.spiralSize(unit, 720) / LyricsPicture.SLACK;
      // The text's length is the ring from one size inside the rim to the label, over the pitch.
      assertThat(unit * size)
          .isCloseTo(
              Math.PI * ((720 - size) * (720 - size) - 144.0 * 144.0) / (1.25 * size),
              within(1e-6));
    }
    assertThat(LyricsPicture.spiralSize(400, 720)).isCloseTo(50.69, within(0.01));
    assertThat(LyricsPicture.spiralSize(400, 360)).isCloseTo(25.35, within(0.01));
    // A very short text: no larger than the largest. A text for which the ring's sum is nought.
    assertThat(LyricsPicture.spiralSize(1, 720)).isEqualTo(220.0);
    assertThat(LyricsPicture.spiralSize(Math.PI / 1.25, 100)).isCloseTo(48 * 0.98, within(1e-9));
    assertThat(LyricsPicture.PITCH).isEqualTo(1.25);
    assertThat(LyricsPicture.LABEL).isEqualTo(0.2);
    assertThat(LyricsPicture.SLACK).isEqualTo(0.98);
  }

  @Test
  void theTextWindsClockwiseFromTheTopInwardHeadsToTheRim() {
    final List<Turned> letters = LyricsPicture.wind("ab", 10, HALF, 100, 200, 110);
    // The first letter starts at the top, one size inside the rim; 5 wide on a radius of 100, it
    // takes 0.05 of angle and is turned by half of that.
    assertThat(letters).hasSize(2);
    assertThat(letters.get(0).letter()).isEqualTo('a');
    assertThat(letters.get(0).x()).isCloseTo(100, within(1e-9));
    assertThat(letters.get(0).y()).isCloseTo(100, within(1e-9));
    assertThat(letters.get(0).angle()).isCloseTo(0.025, within(1e-9));
    // By the second the spiral has come in by that part of a pitch of 12.5.
    final double radius = 100 - 12.5 * 0.05 / (2 * Math.PI);
    final double second = -Math.PI / 2 + 0.05;
    assertThat(letters.get(1).letter()).isEqualTo('b');
    assertThat(letters.get(1).x()).isCloseTo(100 + radius * Math.cos(second), within(1e-9));
    assertThat(letters.get(1).y()).isCloseTo(200 + radius * Math.sin(second), within(1e-9));
    assertThat(letters.get(1).angle()).isCloseTo(0.05 + 5 / radius / 2, within(1e-9));
    assertThat(letters.get(1).x()).isGreaterThan(letters.get(0).x());
    assertThat(LyricsPicture.wind("", 10, HALF, 100, 200, 110)).isEmpty();
  }

  @Test
  void aTextSizedForARecordEndsAtItsLabel() {
    final String text = "la ".repeat(400);
    final double size = LyricsPicture.spiralSize(HALF.applyAsDouble(text), 720);
    final List<Turned> letters = LyricsPicture.wind(text, size, HALF, 0, 0, 720);
    final Turned last = letters.get(letters.size() - 1);
    assertThat(Math.hypot(last.x(), last.y())).isBetween(144.0, 210.0);
    assertThat(Math.hypot(letters.get(0).x(), letters.get(0).y()))
        .isCloseTo(720 - size, within(1e-6));
  }

  @Test
  void aCaptionIsNoWiderThanMostOfTheSheet() {
    assertThat(LyricsPicture.captionSize(5, 1600)).isEqualTo(96.0);
    assertThat(LyricsPicture.captionSize(14, 1600)).isEqualTo(96.0);
    assertThat(LyricsPicture.captionSize(20, 1600)).isEqualTo(68.0);
    assertThat(LyricsPicture.captionSize(20, 800)).isEqualTo(34.0);
  }

  @Test
  void aFaceIsMeasuredAtSizeOne() {
    final BufferedImage scrap = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = scrap.createGraphics();
    final ToDoubleFunction<String> unit =
        LyricsPicture.measure(g, new Font(Font.MONOSPACED, Font.PLAIN, 1));
    g.dispose();
    assertThat(unit.applyAsDouble("")).isZero();
    assertThat(unit.applyAsDouble("a")).isBetween(0.4, 0.8);
    assertThat(unit.applyAsDouble("abcd")).isCloseTo(4 * unit.applyAsDouble("a"), within(0.01));
  }

  @Test
  void aTextTheFaceCanSetKeepsTheFace() {
    final Font face = new Font(Font.MONOSPACED, Font.BOLD, 1).deriveFont(31.5f);
    assertThat(LyricsPicture.faceFor(face, "LOVE")).isSameAs(face);
    assertThat(LyricsPicture.faceFor(face, "")).isSameAs(face);
  }

  @Test
  void aTextTheFaceCannotSetIsDrawnInSerifAtTheSameStyleAndSize() {
    // A private-use character: no font here has a glyph for it, as Baskerville on Linux has
    // none for the little heart.
    final Font face = new Font(Font.MONOSPACED, Font.BOLD | Font.ITALIC, 1).deriveFont(31.5f);
    // Whether the character it can't set comes first or later.
    assertThat(LyricsPicture.faceFor(face, "\uE000A").getFamily()).isEqualTo(Font.SERIF);
    final Font other = LyricsPicture.faceFor(face, "A\uE000");
    assertThat(other.getFamily()).isEqualTo(Font.SERIF);
    assertThat(other.getStyle()).isEqualTo(Font.BOLD | Font.ITALIC);
    assertThat(other.getSize2D()).isEqualTo(31.5f);
  }

  @Test
  void theHeartIsRedCapitalsInsideTheHeartWithTheTitleUnderIt() throws IOException {
    final BufferedImage sheet = read(LyricsPicture.png(Kind.HEART, SONG, "Dana's Day"));
    assertThat(sheet.getWidth()).isEqualTo(1600);
    assertThat(sheet.getHeight()).isEqualTo(2000);
    assertThat(sheet.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    assertThat(sheet.getRGB(1599, 1999) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    final Rectangle2D heart = LyricsPicture.heartShape(1600, 80).getBounds2D();
    final int foot = (int) heart.getMaxY();
    final Rectangle all = new Rectangle(0, 0, 1600, 2000);
    // The words: red, inside the heart's bounds, reaching most of the way across and down.
    final Rectangle words = box(sheet, all, LyricsPictureTest::red);
    assertThat(words.x).isBetween(80, 200);
    assertThat(words.x + words.width).isBetween(1400, 1520);
    assertThat(words.y).isBetween(80, 260);
    // Little hearts fill the tip once the words run out.
    assertThat(words.y + words.height).isBetween(foot - 260, foot);
    assertThat(count(sheet, new Rectangle(0, 80, 1600, 400), LyricsPictureTest::red))
        .isGreaterThan(20_000);
    // Nothing in the notch between the lobes, and no dark ink in the heart.
    assertThat(count(sheet, new Rectangle(780, 0, 40, 300), LyricsPictureTest::red)).isZero();
    assertThat(count(sheet, new Rectangle(0, 0, 1600, foot), LyricsPictureTest::dark)).isZero();
    // The title: dark, centred across, in the middle of the room under the heart.
    final Rectangle title =
        box(sheet, new Rectangle(0, foot, 1600, 2000 - foot), LyricsPictureTest::dark);
    assertThat(title.width).isBetween(350, 600);
    assertThat(title.x + title.width / 2).isBetween(785, 815);
    final int middle = foot + (2000 - foot) / 2;
    assertThat(title.y).isBetween(middle - 75, middle - 25);
    assertThat(title.y + title.height).isBetween(middle + 20, middle + 60);
    assertThat(count(sheet, new Rectangle(0, foot, 1600, 2000 - foot), LyricsPictureTest::red))
        .isZero();
    // Smooth edges: some of the letters' pixels are between the red and the paper.
    assertThat(
            count(
                sheet,
                new Rectangle(0, 80, 1600, 400),
                rgb -> !red(rgb) && rgb != 0xFBF7EF && (rgb >> 16) > 0xB0))
        .isGreaterThan(2_000);
    // Capitals whatever the lyrics' case, and no title leaves the room under the heart empty.
    assertThat(LyricsPicture.png(Kind.HEART, SONG.replace("Dana", "DANA"), "Dana's Day"))
        .isEqualTo(LyricsPicture.png(Kind.HEART, SONG.replace("Dana", "dana"), "Dana's Day"));
    final BufferedImage untitled = read(LyricsPicture.png(Kind.HEART, SONG, ""));
    assertThat(count(untitled, new Rectangle(0, foot, 1600, 2000 - foot), LyricsPictureTest::dark))
        .isZero();
  }

  @Test
  void aLongTitleIsSetSmallerToStayOnTheSheet() throws IOException {
    final BufferedImage sheet =
        read(
            LyricsPicture.png(
                Kind.HEART, SONG, "The Longest Birthday Song Anyone Ever Wrote for Dana"));
    final Rectangle title = box(sheet, new Rectangle(0, 1400, 1600, 600), LyricsPictureTest::dark);
    assertThat(title.width).isBetween(1250, 1370);
    assertThat(title.x + title.width / 2).isBetween(785, 815);
    assertThat(title.height).isLessThan(80);
  }

  @Test
  void theSpiralIsDarkWordsRoundARedLabelWithTheTitleUnderIt() throws IOException {
    final BufferedImage sheet = read(LyricsPicture.png(Kind.SPIRAL, SONG, "Dana's Day"));
    assertThat(sheet.getWidth()).isEqualTo(1600);
    assertThat(sheet.getHeight()).isEqualTo(2000);
    assertThat(sheet.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    // The label: a red disc of radius 112 about (800, 800), with a hole of radius 9.
    final Rectangle label = box(sheet, new Rectangle(0, 0, 1600, 2000), LyricsPictureTest::red);
    assertThat(label.x).isBetween(687, 689);
    assertThat(label.y).isBetween(687, 689);
    assertThat(label.width).isBetween(222, 225);
    assertThat(label.height).isBetween(222, 225);
    assertThat(sheet.getRGB(800, 800) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    assertThat(sheet.getRGB(806, 800) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    assertThat(sheet.getRGB(800, 794) & 0xFFFFFF).isEqualTo(0xFBF7EF);
    assertThat(red(sheet.getRGB(812, 800))).isTrue();
    assertThat(red(sheet.getRGB(800, 788))).isTrue();
    assertThat(red(sheet.getRGB(800, 830))).isTrue();
    // Its edge is smooth: some pixels there are between the red and the paper.
    assertThat(
            count(
                sheet,
                new Rectangle(680, 680, 240, 240),
                rgb -> !red(rgb) && rgb != 0xFBF7EF && (rgb >> 16) > 0xB0))
        .isGreaterThan(100);
    // The type is the size that fills the record, not a small one.
    assertThat(count(sheet, new Rectangle(0, 0, 1600, 1520), LyricsPictureTest::dark))
        .isGreaterThan(60_000);
    // The words: dark, all round the record, inside its rim and outside its label.
    final Rectangle words = box(sheet, new Rectangle(0, 0, 1600, 1520), LyricsPictureTest::dark);
    assertThat(words.x).isBetween(80, 330);
    assertThat(words.y).isBetween(80, 330);
    assertThat(words.x + words.width).isBetween(1270, 1520);
    assertThat(words.y + words.height).isBetween(1270, 1520);
    assertThat(count(sheet, new Rectangle(700, 700, 200, 200), LyricsPictureTest::dark)).isZero();
    // The song starts at the top, reading to the right: its first letters are right of the middle.
    assertThat(
            count(sheet, new Rectangle(800, 80, 300, words.y + 120 - 80), LyricsPictureTest::dark))
        .isGreaterThan(
            3
                * count(
                    sheet,
                    new Rectangle(500, 80, 300, words.y + 40 - 80),
                    LyricsPictureTest::dark));
    // The title, in the middle of the room under the record.
    final Rectangle title = box(sheet, new Rectangle(0, 1520, 1600, 480), LyricsPictureTest::dark);
    assertThat(title.x + title.width / 2).isBetween(785, 815);
    assertThat(title.y).isBetween(1760 - 75, 1760 - 25);
    assertThat(title.y + title.height).isBetween(1760 + 20, 1760 + 60);
    // Not capitals here: the case is the song's.
    assertThat(LyricsPicture.png(Kind.SPIRAL, SONG.replace("Dana", "DANA"), "Dana's Day"))
        .isNotEqualTo(LyricsPicture.png(Kind.SPIRAL, SONG, "Dana's Day"));
  }

  /** The longest run of dark pixels along a row (or down a column) of a part of a sheet. */
  private static int run(final BufferedImage sheet, final Rectangle part, final boolean across) {
    int longest = 0;
    final int lines = across ? part.height : part.width;
    final int length = across ? part.width : part.height;
    for (int line = 0; line < lines; line++) {
      int now = 0;
      for (int at = 0; at < length; at++) {
        final int x = part.x + (across ? at : line);
        final int y = part.y + (across ? line : at);
        now = dark(sheet.getRGB(x, y) & 0xFFFFFF) ? now + 1 : 0;
        longest = Math.max(longest, now);
      }
    }
    return longest;
  }

  @Test
  void theSpiralsLettersTurnWithIt() throws IOException {
    // A song of upright strokes: upright at the top of the record, lying down at its side.
    final BufferedImage sheet = read(LyricsPicture.png(Kind.SPIRAL, "| | | | ".repeat(60), ""));
    final Rectangle top = new Rectangle(700, 80, 200, 720);
    final Rectangle side = new Rectangle(800, 700, 720, 200);
    assertThat(run(sheet, top, false)).isGreaterThan(3 * run(sheet, top, true));
    assertThat(run(sheet, side, true)).isGreaterThan(3 * run(sheet, side, false));
    // The first stroke stands at the very top, just right of the middle line.
    final Rectangle first = box(sheet, new Rectangle(790, 80, 60, 200), LyricsPictureTest::dark);
    assertThat(first.x).isBetween(800, 830);
    assertThat(first.y).isBetween(80, 120);
  }
}
