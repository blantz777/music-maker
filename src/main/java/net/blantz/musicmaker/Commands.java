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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/** Runs a program and waits for it: ffmpeg and ffprobe, for {@link Media}. */
@Component
public class Commands {

  /**
   * What a program left behind.
   *
   * @param exit its exit code
   * @param output what it printed, standard error included
   */
  public record Result(int exit, String output) {}

  /** Creates the runner. */
  public Commands() {
    // Nothing to set up.
  }

  /**
   * Runs a program.
   *
   * @param command the program and its arguments
   * @param timeout how long it may run before it is stopped
   * @return its exit code and output
   * @throws IOException if it can't be started or runs past {@code timeout}
   * @throws InterruptedException if the wait is interrupted (the program is stopped)
   */
  public Result run(final List<String> command, final Duration timeout)
      throws IOException, InterruptedException {
    final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    final AtomicBoolean late = new AtomicBoolean();
    final Thread watchdog =
        Thread.ofVirtual()
            .start(
                () -> {
                  try {
                    if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                      late.set(true);
                      process.destroyForcibly();
                    }
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                });
    try {
      process.getOutputStream().close();
      // Read on this thread: the program blocks once the pipe is full, and the stream ends when
      // it exits or the watchdog stops it.
      final String output =
          new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      final int exit = process.waitFor();
      if (late.get()) {
        throw new IOException(command.get(0) + " ran past " + timeout.toSeconds() + " s");
      }
      return new Result(exit, output);
    } finally {
      watchdog.interrupt();
      process.destroyForcibly();
    }
  }
}
