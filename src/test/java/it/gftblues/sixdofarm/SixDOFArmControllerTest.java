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

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless integration/unit tests for {@link SixDOFArmController} using
 * dependency injection (no physical hardware or native libraries required).
 */
public class SixDOFArmControllerTest {

  @Test
  public void testControllerMovePoseParkCartesianAndProgramExecution(@TempDir Path tempDir) throws Exception {
    ConfigurationStore store = new ConfigurationStore(tempDir.resolve("test.conf.properties"));
    SixDOFArmController controller = new SixDOFArmController(null, null, null, store);
    controller.setSimulation(true);
    try {
      // Safe move to HOME and PARK
      assertTrue(controller.moveToPose(ArmPose.HOME));
      assertEquals(ArmPose.HOME, controller.getCurrentPose());

      controller.moveToOffPosition();
      assertEquals(ArmPose.PARK, controller.getCurrentPose());

      // Cartesian move via IK
      ArmPose reachable = new ArmPose(15, 30, 40, 0, -10, 50);
      double[] xyz = InverseKinematics.forwardKinematics(reachable, controller.getCollisionDetector());
      assertTrue(controller.moveToCartesian(xyz[0], xyz[1], xyz[2], 60.0d));

      // Dry-run verification catches dangerous program
      PierinhoLanguage.VerificationResult bad = controller.verifyProgram("POSE HOME\nSV90\nEV90\n");
      assertFalse(bad.isValid());

      // Valid program with REPEAT, SPEED, WAIT, MOVE runs and finishes cleanly
      String validProg = String.join("\n",
              "POSE HOME",
              "SPEED 80",
              "REPEAT 2",
              "  SH15",
              "  WAIT 10",
              "  SH-15",
              "END",
              "POSE PARK"
      );
      PierinhoLanguage.VerificationResult ok = controller.verifyProgram(validProg);
      assertTrue(ok.isValid(), () -> "Unexpected errors: " + ok.getErrors());

      controller.runProgram(validProg);
      long deadline = System.currentTimeMillis() + 2000L;
      while (controller.isProgramRunning() && System.currentTimeMillis() < deadline) {
        Thread.sleep(20L);
      }
      assertFalse(controller.isProgramRunning());
      assertEquals(ArmPose.PARK, controller.getCurrentPose());
    } finally {
      controller.shutdown();
    }
  }

  @Test
  public void testAbortProgramStopsLongWaitImmediately(@TempDir Path tempDir) throws Exception {
    ConfigurationStore store = new ConfigurationStore(tempDir.resolve("abort.conf.properties"));
    SixDOFArmController controller = new SixDOFArmController(null, null, null, store);
    controller.setSimulation(true);
    try {
      controller.runProgram("POSE HOME\nWAIT 10000\nSH45\n");
      Thread.sleep(50L);
      assertTrue(controller.isProgramRunning());

      controller.abortProgram();
      long deadline = System.currentTimeMillis() + 1000L;
      while (controller.isProgramRunning() && System.currentTimeMillis() < deadline) {
        Thread.sleep(15L);
      }
      assertFalse(controller.isProgramRunning());
      assertEquals(0, controller.getCurrentPose().getShoulderHorizontal());
    } finally {
      controller.shutdown();
    }
  }
}
