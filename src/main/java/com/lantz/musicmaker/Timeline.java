package com.lantz.musicmaker;

import java.util.ArrayList;
import java.util.List;

/**
 * When each picture of a slideshow is on screen. The pictures fill the audio's whole length,
 * crossfading into each other; when there are few pictures for a long piece they come round again,
 * so none stays much longer than {@link #LONGEST} seconds. The page and the MP4 both follow it.
 */
public final class Timeline {

  /** How long one picture fades into the next, in seconds. */
  public static final double FADE = 1.0;

  /** About the longest one picture stays, in seconds; past it the pictures come round again. */
  static final double LONGEST = 12.0;

  /** The most segments, however long the audio: the MP4 command takes one input per segment. */
  static final int MOST = 90;

  /**
   * One picture's time on screen.
   *
   * @param slide which picture, from 0
   * @param start when it starts to fade in, in seconds from the start of the audio
   * @param seconds how long it is on screen, both fades included
   */
  public record Segment(int slide, double start, double seconds) {}

  private Timeline() {}

  /**
   * Lays the pictures over the audio.
   *
   * @param seconds the audio's length
   * @param slides how many pictures there are
   * @return the segments in order; empty when there is no picture or no audio
   */
  public static List<Segment> of(final double seconds, final int slides) {
    final List<Segment> segments = new ArrayList<>();
    // No picture or no audio gives a count of zero or less, so nothing is added.
    final int shown = Math.max(slides, 0);
    final int rounds = (int) Math.ceil(seconds / (shown * LONGEST));
    final int count = Math.min(shown * rounds, Math.max(shown, MOST));
    // Each next segment starts one fade before the one before it ends.
    final double each = (seconds + (count - 1) * FADE) / count;
    for (int i = 0; i < count; i++) {
      // Plus zero: a single picture shorter than the fade would start at minus zero.
      segments.add(new Segment(i % slides, i * (each - FADE) + 0.0, each));
    }
    return segments;
  }
}
