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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The line painted slideshows wait in. The art server paints one picture at a time, so slideshows
 * painted together would take turns picture by picture and all finish late; here one is painted at
 * a time, in the order they came, and the others know how much is ahead of them.
 */
final class WaitingLine {

  /**
   * What is ahead of a slideshow.
   *
   * @param shows how many slideshows are painted before it
   * @param pictures how many pictures those still have to paint
   */
  record Ahead(int shows, int pictures) {}

  /** Each slideshow's pictures still to paint, the one being painted first. */
  private final Map<String, Integer> left = new LinkedHashMap<>();

  private final ReentrantLock lock = new ReentrantLock();
  private final Condition moved = lock.newCondition();

  /**
   * Joins the line and returns when it is this slideshow's turn. Every return, and every interrupt,
   * must be followed by {@link #leave(String)}.
   *
   * @param id the slideshow
   * @param pictures how many pictures it will have painted
   * @throws InterruptedException if interrupted while waiting; it is still in the line then
   */
  void enter(final String id, final int pictures) throws InterruptedException {
    lock.lock();
    try {
      left.put(id, pictures);
      while (!left.keySet().iterator().next().equals(id)) moved.await();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Notes that one of a slideshow's pictures is painted.
   *
   * @param id the slideshow
   */
  void painted(final String id) {
    lock.lock();
    try {
      left.computeIfPresent(id, (key, pictures) -> Math.max(0, pictures - 1));
    } finally {
      lock.unlock();
    }
  }

  /**
   * Leaves the line, done or not; the next slideshow's turn begins.
   *
   * @param id the slideshow; one that isn't in the line is fine
   */
  void leave(final String id) {
    lock.lock();
    try {
      left.remove(id);
      moved.signalAll();
    } finally {
      lock.unlock();
    }
  }

  /**
   * What is ahead of a slideshow.
   *
   * @param id the slideshow
   * @return nothing ahead when it is its turn, or when it isn't in the line
   */
  Ahead ahead(final String id) {
    lock.lock();
    try {
      int shows = 0;
      int pictures = 0;
      for (final Map.Entry<String, Integer> other : left.entrySet()) {
        if (other.getKey().equals(id)) return new Ahead(shows, pictures);
        shows++;
        pictures += other.getValue();
      }
      return new Ahead(0, 0);
    } finally {
      lock.unlock();
    }
  }
}
