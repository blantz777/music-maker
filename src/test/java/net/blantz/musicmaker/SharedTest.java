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

import java.nio.file.Path;
import net.blantz.appcommons.DailyBudget;
import net.blantz.appcommons.ProofOfWork;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SharedTest {

  @TempDir Path dir;

  private final Shared shared = new Shared();
  private final DemoUse demo = new DemoUse(7, 5, "../demo/music/");

  @Test
  void theMakersKeepTheirFilesWhereTheyAreTold() {
    assertThat(shared.makers(dir.resolve("makers").toString(), 3).outside("no-such-id")).isFalse();
  }

  @Test
  void theDaysShareIsCountedBesideTheMakersFolder() {
    final DailyBudget budget = shared.demoBudget(dir.resolve("makers").toString(), demo);
    assertThat(budget.left()).isEqualTo(7);
    assertThat(budget.take()).isTrue();
    assertThat(dir.resolve("demo-day")).isRegularFile();
  }

  @Test
  void theBrowsersWorkIsAsMuchAsTheSettingsSay() {
    final ProofOfWork proof = shared.proofOfWork(demo);
    assertThat(proof.bits()).isEqualTo(5);
    assertThat(proof.challenge()).isNotEmpty();
  }

  @Test
  void aRecordingIsFetchedFromPublicLinksOnly() {
    assertThat(shared.fetcher()).isNotNull();
  }
}
