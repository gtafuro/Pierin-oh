package it.gftblues.sixdofarm.ai;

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

import it.gftblues.sixdofarm.ArmPose;
import it.gftblues.sixdofarm.CollisionDetector;
import it.gftblues.sixdofarm.PierinhoLanguage;
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import it.gftblues.sixdofarm.vision.WorkspaceCalibrator;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link GeminiCliAssistant} (using mocked CLI execution).
 */
public class GeminiCliAssistantTest {

  @Test
  public void testExtractsScriptResolvesPixelMacrosAndVerifiesCleanly() {
    double[][] pixels = {
      {100, 100}, {500, 100}, {500, 300}, {100, 300}
    };
    WorkspaceCalibrator cal = WorkspaceCalibrator.fromFourPoints(
            pixels, WorkspaceCalibrator.DEFAULT_WORLD_CORNERS);

    GeminiCliAssistant.CommandRunner mockRunner = (cmd, workDir, timeout) -> {
      assertTrue(cmd.contains("--skip-trust"));
      assertTrue(cmd.contains("--approval-mode"));
      assertTrue(cmd.contains("plan"));
      String out = "Here is your script:\n```piho\n"
              + "arm.speed(75)\n"
              + "arm.home()\n"
              + "arm.goto(px(300, 200, 0.28), 90)\n"
              + "arm.goto(px(300, 200, 0.24), 90)\n"
              + "arm.clamp(70)\n"
              + "arm.park()\n"
              + "```\n";
      return new GeminiCliAssistant.CommandResult(0, out, "");
    };

    GeminiCliAssistant assistant = new GeminiCliAssistant(mockRunner, "gemini", "gemini-2.5-flash", 30L);
    CollisionDetector cd = new CollisionDetector();
    SensorRegistry sr = new SensorRegistry();

    GeminiCliAssistant.AssistantResult res = assistant.generateAndVerify(
            "Prendi l'oggetto al centro",
            ArmPose.HOME,
            new double[]{0.0, 0.0, 0.495},
            Collections.emptyMap(),
            Path.of("/tmp/snap.png"),
            640,
            480,
            cal,
            code -> PierinhoLanguage.verifyProgram(code, ArmPose.HOME, cd, sr)
    );

    assertTrue(res.isCliSucceeded());
    assertTrue(res.isReadyToRun(), () -> "Errors: " + res.getErrorMessage());
    assertFalse(res.wasRetried());
    assertTrue(res.getScript().contains("vec3(0.0000, 0.2650, 0.2400)"), () -> res.getScript());
  }

  @Test
  public void testAutoRetriesOnceWhenFirstScriptFailsDeterministicVerify() {
    AtomicInteger calls = new AtomicInteger(0);
    GeminiCliAssistant.CommandRunner mockRunner = (cmd, workDir, timeout) -> {
      int n = calls.incrementAndGet();
      if (n == 1) {
        // Unreachable coordinate triggers deterministic Verify failure
        return new GeminiCliAssistant.CommandResult(0, "```piho\narm.home()\narm.goto(0.5, 0.5, 0.5, 90)\n```", "");
      }
      // Second call fixes the coordinate after receiving verifier errors
      String promptArg = cmd.get(cmd.size() - 1);
      assertTrue(promptArg.contains("VERIFICATION ERRORS"));
      return new GeminiCliAssistant.CommandResult(0, "```piho\narm.home()\narm.goto(0.0, 0.27, 0.28, 90)\narm.park()\n```", "");
    };

    GeminiCliAssistant assistant = new GeminiCliAssistant(mockRunner, "gemini", "", 30L);
    CollisionDetector cd = new CollisionDetector();
    SensorRegistry sr = new SensorRegistry();

    GeminiCliAssistant.AssistantResult res = assistant.generateAndVerify(
            "Muovi avanti",
            ArmPose.HOME,
            new double[]{0.0, 0.0, 0.495},
            Collections.emptyMap(),
            null,
            0,
            0,
            null,
            code -> PierinhoLanguage.verifyProgram(code, ArmPose.HOME, cd, sr)
    );

    assertEquals(2, calls.get());
    assertTrue(res.isCliSucceeded());
    assertTrue(res.isReadyToRun(), () -> "Errors: " + res.getErrorMessage());
    assertTrue(res.wasRetried());
  }
}
