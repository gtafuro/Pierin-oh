package it.gftblues.sixdofarm;

/**
 * Copyright 2020 Gabriele Tafuro
 * 
 * This file is part of Pierin-oh!.
 *
 * Pierin-oh! is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 *  Pierin-oh! is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link PierinhoCLI}.
 */
public class PierinhoCLITest {

  @Test
  public void testHelpPrintsUsageAndReturnsZero() {
    ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
    ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

    int code = PierinhoCLI.run(
            new String[]{"--help"},
            new PrintStream(outBuf, true, StandardCharsets.UTF_8),
            new PrintStream(errBuf, true, StandardCharsets.UTF_8)
    );
    assertEquals(0, code);
    assertTrue(outBuf.toString(StandardCharsets.UTF_8).contains("Pierin-oh! CLI"));
  }

  @Test
  public void testVerifyValidAndInvalidPrograms(@TempDir Path tempDir) throws Exception {
    Path validFile = tempDir.resolve("ok.piho");
    Files.writeString(validFile, "POSE HOME\nSPEED 80\nSH15\nPOSE PARK\nRELAX\n", StandardCharsets.UTF_8);

    Path badFile = tempDir.resolve("collision.piho");
    Files.writeString(badFile, "POSE HOME\nSV90\nEV90\n", StandardCharsets.UTF_8);

    ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
    ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

    int okCode = PierinhoCLI.run(
            new String[]{"--verify", validFile.toString()},
            new PrintStream(outBuf, true, StandardCharsets.UTF_8),
            new PrintStream(errBuf, true, StandardCharsets.UTF_8)
    );
    assertEquals(0, okCode);
    assertTrue(outBuf.toString(StandardCharsets.UTF_8).contains("OK:"));

    int badCode = PierinhoCLI.run(
            new String[]{"--verify", badFile.toString()},
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            new PrintStream(errBuf, true, StandardCharsets.UTF_8)
    );
    assertEquals(1, badCode);
    assertTrue(errBuf.toString(StandardCharsets.UTF_8).contains("collision"));
  }

  @Test
  public void testRunInSimulationMode(@TempDir Path tempDir) throws Exception {
    Path script = tempDir.resolve("sim.piho");
    Files.writeString(script, "POSE HOME\nSH20\nWAIT 5\nPOSE PARK\nRELAX\n", StandardCharsets.UTF_8);

    ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
    ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

    int code = PierinhoCLI.run(
            new String[]{"--simulate", "--run", script.toString()},
            new PrintStream(outBuf, true, StandardCharsets.UTF_8),
            new PrintStream(errBuf, true, StandardCharsets.UTF_8)
    );
    assertEquals(0, code, () -> "stderr: " + errBuf.toString(StandardCharsets.UTF_8));
    assertTrue(outBuf.toString(StandardCharsets.UTF_8).contains("Done."));
  }
}
