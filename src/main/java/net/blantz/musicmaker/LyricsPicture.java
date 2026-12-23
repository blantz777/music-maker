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

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import javax.imageio.ImageIO;

/**
 * A song's lyrics as a picture to print: set inside a heart, or wound like a record's groove. Drawn
 * here, by no model, so every word is the song's own; the type is as large as lets the whole song
 * fit. Where each word goes is worked out apart from the drawing ({@link #fill}, {@link #wind}),
 * from how wide a face sets a text at size 1.
 */
public final class LyricsPicture {

  /** The shapes the lyrics are set in. */
  public enum Kind {
    /** Row by row inside a heart, in capitals. */
    HEART,
    /** Along a spiral from the rim inward, round a record's label. */
    SPIRAL
  }

  /** A word and where its left end sits on its baseline. */
  record Placed(String text, double x, double y) {}

  /** A letter of the spiral: where its foot starts, and how far it is turned. */
  record Turned(char letter, double x, double y, double angle) {}

  /** The sheet, in pixels: four by five, enough for a print 20 cm wide. */
  static final int WIDTH = 1600;

  static final int HEIGHT = 2000;

  /** The room left clear at each side of the shape and above it. */
  static final int MARGIN = 80;

  /** A row's height, and where its baseline lies in it, in type sizes. */
  static final double LEADING = 1.12;

  static final double BASELINE = 0.82;

  /** The room kept clear between a row's ends and the shape's edge, in type sizes. */
  static final double INSET = 0.35;

  /** The most a gap between two words is stretched, in spaces. */
  static final double STRETCH = 3;

  /** The smallest and largest type tried. */
  static final double SMALLEST = 8;

  static final double LARGEST = 220;

  /** How far apart the spiral's turns are, in type sizes. */
  static final double PITCH = 1.25;

  /** The part of the record's radius left to its label. */
  static final double LABEL = 0.2;

  /** How much smaller the spiral's type is than the size that would just fill it. */
  static final double SLACK = 0.98;

  static final int PAPER = 0xFBF7EF;
  static final int INK = 0x2B2622;
  static final int RED = 0xA3212B;

  private static final String HEART_SIGN = "♥";
  private static final String FACE = "Baskerville";

  private LyricsPicture() {}

  /**
   * The picture.
   *
   * @param kind the shape
   * @param lyrics the song's lyrics, with their section headings
   * @param title the song's title, lettered under the shape
   * @return the PNG file's bytes
   * @throws IOException if the picture can't be written
   */
  public static byte[] png(final Kind kind, final String lyrics, final String title)
      throws IOException {
    final BufferedImage sheet = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(new Color(PAPER));
    g.fillRect(0, 0, WIDTH, HEIGHT);
    g.addRenderingHints(
        Map.of(
            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON,
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON));
    final List<String> words = words(lyrics);
    final double foot = kind == Kind.HEART ? heart(g, words) : spiral(g, words);
    caption(g, title, foot);
    g.dispose();
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(sheet, "png", out);
    return out.toByteArray();
  }

  /** The lyrics' words in order, without the section headings ({@code [Chorus]}). */
  static List<String> words(final String lyrics) {
    final List<String> words = new ArrayList<>();
    for (final String line : lyrics.split("\n", -1)) {
      final String text = line.strip();
      if (text.isEmpty() || text.startsWith("[")) continue;
      words.addAll(List.of(text.split("\\s+")));
    }
    return words;
  }

  /** How wide a face sets a text at size 1, in the face that will draw it ({@link #faceFor}). */
  static ToDoubleFunction<String> measure(final Graphics2D g, final Font face) {
    final Font big = face.deriveFont(1000f);
    return text -> g.getFontMetrics(faceFor(big, text)).stringWidth(text) / 1000.0;
  }

  /**
   * The face that draws a text: the lettering face, or Java's own serif in the same style and size
   * when the face has no glyph for part of it. macOS borrows a missing glyph (the little heart)
   * from another font by itself; Linux draws an empty box.
   *
   * @param face the lettering face
   * @param text what is to be drawn
   * @return the face to draw it in
   */
  static Font faceFor(final Font face, final String text) {
    if (face.canDisplayUpTo(text) < 0) return face;
    return new Font(Font.SERIF, face.getStyle(), 1).deriveFont(face.getSize2D());
  }

  /** Draws the heart of words; returns where it ends. */
  private static double heart(final Graphics2D g, final List<String> lyrics) {
    final Shape shape = heartShape(WIDTH, MARGIN);
    final Font face = new Font(FACE, Font.BOLD, 1);
    final ToDoubleFunction<String> unit = measure(g, face);
    final List<String> words = new ArrayList<>();
    for (final String word : lyrics) words.add(word.toUpperCase(Locale.ROOT));
    final double size = fit(shape, words, unit);
    // The room left at the tip is filled with little hearts, not left empty.
    words.addAll(Collections.nCopies(400, HEART_SIGN));
    g.setColor(new Color(RED));
    final Font sized = face.deriveFont((float) size);
    for (final Placed word : fill(shape, words, size, unit)) {
      g.setFont(faceFor(sized, word.text()));
      g.drawString(word.text(), (float) word.x(), (float) word.y());
    }
    return shape.getBounds2D().getMaxY();
  }

  /** Draws the record of words; returns where it ends. */
  private static double spiral(final Graphics2D g, final List<String> lyrics) {
    final double outer = WIDTH / 2.0 - MARGIN;
    final double cx = WIDTH / 2.0;
    final double cy = MARGIN + outer;
    final Font face = new Font(FACE, Font.PLAIN, 1);
    final ToDoubleFunction<String> unit = measure(g, face);
    final String text = String.join(" ", lyrics);
    final double size = spiralSize(unit.applyAsDouble(text), outer);
    g.setColor(new Color(INK));
    g.setFont(face.deriveFont((float) size));
    for (final Turned letter : wind(text, size, unit, cx, cy, outer)) {
      final AffineTransform before = g.getTransform();
      g.translate(letter.x(), letter.y());
      g.rotate(letter.angle());
      g.drawString(String.valueOf(letter.letter()), 0f, 0f);
      g.setTransform(before);
    }
    final double label = outer * LABEL * 0.78;
    g.setColor(new Color(RED));
    g.fill(new Ellipse2D.Double(cx - label, cy - label, label * 2, label * 2));
    g.setColor(new Color(PAPER));
    g.fill(new Ellipse2D.Double(cx - 9, cy - 9, 18, 18));
    return cy + outer;
  }

  /** The title, in the middle of the room under the shape, no wider than 85% of the sheet. */
  private static void caption(final Graphics2D g, final String title, final double under) {
    final Font face = new Font(FACE, Font.BOLD | Font.ITALIC, 1);
    final double wide = measure(g, face).applyAsDouble(title);
    final double size = captionSize(wide, WIDTH);
    g.setFont(face.deriveFont((float) size));
    g.setColor(new Color(INK));
    final double room = HEIGHT - under;
    g.drawString(
        title, (float) ((WIDTH - wide * size) / 2), (float) (under + room / 2 + size * 0.3));
  }

  /** A caption's type size: 96, or less for a title wider than 85% of the sheet at that. */
  static double captionSize(final double unitWidth, final int width) {
    return Math.min(96, width * 0.85 / unitWidth);
  }

  /**
   * A heart as wide as a sheet less its margins, its top one margin down.
   *
   * @param width the sheet's width
   * @param margin the room at each side and above
   * @return the heart
   */
  static Shape heartShape(final int width, final int margin) {
    final Path2D heart = new Path2D.Double();
    heart.moveTo(0, -5);
    for (int i = 1; i < 720; i++) {
      final double t = Math.PI * i / 360;
      heart.lineTo(
          16 * Math.pow(Math.sin(t), 3),
          -(13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t)));
    }
    final Rectangle2D bounds = heart.getBounds2D();
    final double scale = (width - 2.0 * margin) / bounds.getWidth();
    final AffineTransform place = new AffineTransform();
    place.translate(width / 2.0, margin);
    place.scale(scale, scale);
    // The curve is the same on both sides of nought across, so only its top is moved.
    place.translate(0, -bounds.getMinY());
    return place.createTransformedShape(heart);
  }

  /**
   * The stretches of a row that lie inside a shape at both the row's top and its foot, each drawn
   * in by an inset at both ends; a stretch no longer than the two insets is left out.
   */
  static List<double[]> spans(
      final Shape shape, final double top, final double foot, final double inset) {
    final Rectangle2D bounds = shape.getBounds2D();
    final int to = (int) bounds.getMaxX() + 2;
    final List<double[]> spans = new ArrayList<>();
    boolean open = false;
    int start = 0;
    for (int x = (int) bounds.getMinX() - 1; x < to; x++) {
      final boolean inside = shape.contains(x, top) && shape.contains(x, foot);
      // A stretch that isn't open starts here, so it has no length yet.
      if (!open) start = x;
      if (!inside && x - start > 2 * inset) {
        spans.add(new double[] {start + inset, x - inset});
      }
      open = inside;
    }
    return spans;
  }

  /**
   * Sets words row by row inside a shape, each row's words spread to fill its stretch (a gap at
   * most {@link #STRETCH} spaces wide) and centred in it.
   *
   * @param shape the shape
   * @param words the words, in order
   * @param size the type size
   * @param unit how wide the face sets a text at size 1
   * @return the words that found room, in order: all of them if the shape holds them at this size
   */
  static List<Placed> fill(
      final Shape shape,
      final List<String> words,
      final double size,
      final ToDoubleFunction<String> unit) {
    final Rectangle2D bounds = shape.getBounds2D();
    final double row = size * LEADING;
    final double space = unit.applyAsDouble(" ") * size;
    final List<Placed> placed = new ArrayList<>();
    int next = 0;
    for (double y = bounds.getMinY(); y < bounds.getMaxY(); y += row) {
      for (final double[] span : spans(shape, y, y + row, size * INSET)) {
        final double room = span[1] - span[0];
        final List<String> line = new ArrayList<>();
        double used = 0;
        while (next < words.size()) {
          final double more =
              unit.applyAsDouble(words.get(next)) * size + (line.isEmpty() ? 0 : space);
          if (used + more > room) break;
          used += more;
          line.add(words.get(next++));
        }
        final int gaps = line.size() - 1;
        final double gap = gaps > 0 ? Math.min(space + (room - used) / gaps, space * STRETCH) : 0;
        double x = span[0] + (room - (used + gaps * (gap - space))) / 2;
        for (final String word : line) {
          placed.add(new Placed(word, x, y + size * BASELINE));
          x += unit.applyAsDouble(word) * size + gap;
        }
      }
    }
    return placed;
  }

  /**
   * The largest type at which a shape holds all the words, to within a hundredth; {@link #SMALLEST}
   * if even that is too large.
   */
  static double fit(
      final Shape shape, final List<String> words, final ToDoubleFunction<String> unit) {
    double low = SMALLEST;
    double high = LARGEST;
    while (high - low > 0.01) {
      final double middle = (low + high) / 2;
      if (fill(shape, words, middle, unit).size() == words.size()) low = middle;
      else high = middle;
    }
    return low;
  }

  /**
   * The type size at which a text just fills a record's grooves. Wound inward from one type size
   * inside the rim to the label, in turns one pitch apart, a spiral is as long as the ring between
   * those two radii is large, divided by the pitch; the size is the one at which that is the text's
   * length, less a little slack.
   *
   * @param unitWidth how wide the text is at size 1
   * @param outer the record's radius
   * @return the size, at most {@link #LARGEST}
   */
  static double spiralSize(final double unitWidth, final double outer) {
    final double inner = outer * LABEL;
    final double ring = outer * outer - inner * inner;
    final double a = PITCH * unitWidth / Math.PI - 1;
    final double size = ring / (outer + Math.sqrt(outer * outer + a * ring));
    return Math.min(LARGEST, size * SLACK);
  }

  /**
   * Winds a text clockwise along a spiral from the top of a record's rim inward, each letter's head
   * toward the rim, so that at the top it reads from left to right.
   *
   * @param text the text
   * @param size the type size
   * @param unit how wide the face sets a text at size 1
   * @param cx the record's middle
   * @param cy the record's middle
   * @param outer the first turn's baseline radius plus one type size
   * @return each letter's place
   */
  static List<Turned> wind(
      final String text,
      final double size,
      final ToDoubleFunction<String> unit,
      final double cx,
      final double cy,
      final double outer) {
    final List<Turned> letters = new ArrayList<>();
    final double pitch = size * PITCH;
    double radius = outer - size;
    double angle = -Math.PI / 2;
    for (int i = 0; i < text.length(); i++) {
      final char letter = text.charAt(i);
      final double turn = unit.applyAsDouble(String.valueOf(letter)) * size / radius;
      // Turned as the spiral runs at the letter's middle.
      letters.add(
          new Turned(
              letter,
              cx + radius * Math.cos(angle),
              cy + radius * Math.sin(angle),
              angle + turn / 2 + Math.PI / 2));
      angle += turn;
      radius -= pitch * turn / (2 * Math.PI);
    }
    return letters;
  }
}
