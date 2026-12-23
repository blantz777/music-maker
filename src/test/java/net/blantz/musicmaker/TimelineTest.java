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

import java.util.List;
import org.junit.jupiter.api.Test;

class TimelineTest {

  @Test
  void thePicturesFillTheAudioEachFadingIntoTheNext() {
    final List<Timeline.Segment> t = Timeline.of(28, 3);
    assertThat(t).extracting(Timeline.Segment::slide).containsExactly(0, 1, 2);
    // 3 segments with 2 one-second overlaps cover 28 s: 10 s each.
    assertThat(t).extracting(Timeline.Segment::seconds).containsOnly(10.0);
    assertThat(t).extracting(Timeline.Segment::start).containsExactly(0.0, 9.0, 18.0);
    final Timeline.Segment last = t.get(2);
    assertThat(last.start() + last.seconds()).isEqualTo(28.0);
  }

  @Test
  void fewPicturesForALongPieceComeRoundAgain() {
    // 3 pictures over 72 s would stay 24 s each: two rounds of 12 s or so instead.
    final List<Timeline.Segment> t = Timeline.of(72, 3);
    assertThat(t).extracting(Timeline.Segment::slide).containsExactly(0, 1, 2, 0, 1, 2);
    assertThat(t.get(0).seconds()).isCloseTo(77.0 / 6, within(1e-9));
    assertThat(t.get(5).start() + t.get(5).seconds()).isCloseTo(72.0, within(1e-9));
    // Exactly one round's worth is still one round; a little more is two.
    assertThat(Timeline.of(3 * Timeline.LONGEST, 3)).hasSize(3);
    assertThat(Timeline.of(3 * Timeline.LONGEST + 0.5, 3)).hasSize(6);
  }

  @Test
  void paintedPicturesStayLongerAndEveryPictureMovesAnotherWayEachRound() {
    // 8 painted pictures over 202 s: once each, about 26 s; as photos they come round 3 times.
    assertThat(Timeline.of(202, 8, true)).hasSize(8);
    assertThat(Timeline.of(202, 8, false)).hasSize(24);
    assertThat(Timeline.of(8 * Timeline.PAINTED, 8, true)).hasSize(8);
    assertThat(Timeline.of(8 * Timeline.PAINTED + 0.5, 8, true)).hasSize(16);
    assertThat(Timeline.of(60, 5))
        .extracting(Timeline.Segment::move)
        .containsExactly(0, 1, 2, 3, 0);
    // Round two starts one move on, so picture 0 zooms in, then out, then pans.
    assertThat(Timeline.of(72, 2))
        .extracting(Timeline.Segment::move)
        .containsExactly(0, 1, 3, 0, 2, 3);
  }

  @Test
  void aVeryLongPieceStopsAddingSegments() {
    // 2 pictures over an hour would take 150 rounds: capped at MOST segments.
    final List<Timeline.Segment> t = Timeline.of(3600, 2);
    assertThat(t).hasSize(Timeline.MOST);
    assertThat(t.get(Timeline.MOST - 1).slide()).isEqualTo(1);
    assertThat(t.get(Timeline.MOST - 1).start() + t.get(0).seconds())
        .isCloseTo(3600.0, within(1e-6));
    // More pictures than the cap are all shown once.
    assertThat(Timeline.of(60, Timeline.MOST + 5)).hasSize(Timeline.MOST + 5);
  }

  @Test
  void nothingToShowIsEmpty() {
    assertThat(Timeline.of(30, 0)).isEmpty();
    assertThat(Timeline.of(0, 3)).isEmpty();
    assertThat(Timeline.of(-1, 3)).isEmpty();
    assertThat(Timeline.of(30, -1)).isEmpty();
    assertThat(Timeline.of(0.5, 1)).containsExactly(new Timeline.Segment(0, 0, 0.5, 0));
  }
}
