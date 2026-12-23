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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class WaitingLineTest {

  private final WaitingLine line = new WaitingLine();

  /** Enters the line on a thread of its own; the latch opens when its turn has come. */
  private CountDownLatch enters(final String id, final int pictures) {
    final CountDownLatch turn = new CountDownLatch(1);
    Thread.ofVirtual()
        .start(
            () -> {
              try {
                line.enter(id, pictures);
                turn.countDown();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
    return turn;
  }

  private void until(final WaitingLine.Ahead ahead, final String id) throws InterruptedException {
    for (int i = 0; i < 500 && !ahead.equals(line.ahead(id)); i++) Thread.sleep(10);
    assertThat(line.ahead(id)).isEqualTo(ahead);
  }

  @Test
  void theFirstInLineHasNothingAheadAndDoesNotWait() throws Exception {
    line.enter("a", 4);
    assertThat(line.ahead("a")).isEqualTo(new WaitingLine.Ahead(0, 0));
    // Entering again is still its turn.
    line.enter("a", 4);
    assertThat(line.ahead("nobody")).isEqualTo(new WaitingLine.Ahead(0, 0));
    line.leave("nobody");
    assertThat(line.ahead("a")).isEqualTo(new WaitingLine.Ahead(0, 0));
  }

  @Test
  void theOthersWaitTheirTurnInTheOrderTheyCame() throws Exception {
    line.enter("a", 2);
    final CountDownLatch second = enters("b", 3);
    until(new WaitingLine.Ahead(1, 2), "b");
    final CountDownLatch third = enters("c", 1);
    until(new WaitingLine.Ahead(2, 5), "c");
    assertThat(second.await(100, TimeUnit.MILLISECONDS)).isFalse();

    // Each painted picture is one less to wait for, never fewer than none.
    line.painted("a");
    assertThat(line.ahead("b")).isEqualTo(new WaitingLine.Ahead(1, 1));
    line.painted("a");
    line.painted("a");
    line.painted("nobody");
    assertThat(line.ahead("b")).isEqualTo(new WaitingLine.Ahead(1, 0));
    assertThat(line.ahead("c")).isEqualTo(new WaitingLine.Ahead(2, 3));

    line.leave("a");
    assertThat(second.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(line.ahead("b")).isEqualTo(new WaitingLine.Ahead(0, 0));
    assertThat(line.ahead("c")).isEqualTo(new WaitingLine.Ahead(1, 3));
    assertThat(third.await(100, TimeUnit.MILLISECONDS)).isFalse();

    line.leave("b");
    assertThat(third.await(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void oneThatGivesUpWaitingLetsTheNextThrough() throws Exception {
    line.enter("a", 1);
    final CountDownLatch second = enters("b", 1);
    until(new WaitingLine.Ahead(1, 1), "b");
    final CountDownLatch third = enters("c", 1);
    until(new WaitingLine.Ahead(2, 2), "c");
    line.leave("b");
    assertThat(line.ahead("c")).isEqualTo(new WaitingLine.Ahead(1, 1));
    line.leave("a");
    assertThat(third.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(second.getCount()).isEqualTo(1);
  }
}
