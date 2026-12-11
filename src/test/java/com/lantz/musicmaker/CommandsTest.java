package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommandsTest {

  private final Commands commands = new Commands();

  @Test
  void aProgramsOutputAndExitCodeComeBack() throws Exception {
    final Commands.Result ok =
        commands.run(List.of("/bin/sh", "-c", "echo out; echo err >&2"), Duration.ofSeconds(10));
    assertThat(ok.exit()).isZero();
    assertThat(ok.output()).contains("out").contains("err");
    assertThat(commands.run(List.of("/bin/sh", "-c", "exit 3"), Duration.ofSeconds(10)).exit())
        .isEqualTo(3);
  }

  @Test
  void aProgramThatWaitsForInputGetsNone() throws Exception {
    assertThat(commands.run(List.of("/bin/cat"), Duration.ofSeconds(10)).exit()).isZero();
  }

  @Test
  void aProgramThatRunsTooLongIsStopped() {
    final long began = System.nanoTime();
    assertThatThrownBy(
            () -> commands.run(List.of("/bin/sh", "-c", "exec sleep 30"), Duration.ofSeconds(1)))
        .isInstanceOf(IOException.class)
        .hasMessage("/bin/sh ran past 1 s");
    assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(15));
  }

  @Test
  void aProgramThatIsNotThereIsAnError() {
    assertThatThrownBy(() -> commands.run(List.of("/no/such/program"), Duration.ofSeconds(1)))
        .isInstanceOf(IOException.class);
  }

  @Test
  void anInterruptedWaitStopsTheProgram() throws Exception {
    final Thread caller = Thread.currentThread();
    Thread.ofVirtual()
        .start(
            () -> {
              try {
                Thread.sleep(300);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              caller.interrupt();
            });
    try {
      // The read itself isn't interruptible: the timeout ends it, and the wait then reports it.
      assertThatThrownBy(
              () -> commands.run(List.of("/bin/sh", "-c", "exec sleep 30"), Duration.ofSeconds(1)))
          .isInstanceOfAny(InterruptedException.class, IOException.class);
    } finally {
      Thread.interrupted();
    }
  }
}
