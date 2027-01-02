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

import it.gftblues.sixdofarm.controllers.GameController;
import it.gftblues.sixdofarm.joints.Clamp;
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
    controller.setSimulationMode(true);
    try {
      assertTrue(controller.moveToPose(ArmPose.HOME));
      assertEquals(ArmPose.HOME, controller.getCurrentPose());

      controller.moveToOffPosition();
      assertEquals(ArmPose.PARK, controller.getCurrentPose());

      ArmPose reachable = new ArmPose(15, 30, 40, 0, -10, 50);
      double[] xyz = InverseKinematics.forwardKinematics(reachable, controller.getCollisionDetector());
      assertTrue(controller.moveToCartesian(xyz[0], xyz[1], xyz[2], 60.0d));

      PierinhoLanguage.VerificationResult bad = controller.verifyProgram("arm.home()\narm.sv(90)\narm.ev(90)\n");
      assertFalse(bad.isValid());

      String validProg = String.join("\n",
              "arm.home()",
              "arm.speed(80)",
              "repeat (2) {",
              "  arm.sh(15)",
              "  wait(10)",
              "  arm.sh(-15)",
              "}",
              "arm.park()"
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
    controller.setSimulationMode(true);
    try {
      controller.runProgram("arm.home()\nwait(10000)\narm.sh(45)\n");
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

  @Test
  public void testGamepadAxisInversionAffectsAnalogAndDigitalControls(@TempDir Path tempDir) throws Exception {
    ConfigurationStore store = new ConfigurationStore(tempDir.resolve("invert.conf.properties"));
    SixDOFArmController controller = new SixDOFArmController(null, null, null, store);
    controller.setSimulationMode(true);
    controller.enableGameControllers(true);
    try {
      controller.moveToPose(ArmPose.HOME);

      // Normal direction
      controller.analogActionPerformed(GameController.COMPONENT_INC_SH, 10.0f);
      assertEquals(10, controller.getCurrentPose().getShoulderHorizontal());

      // Inverted SH and clamp
      controller.setGamepadInvertAxis("SH", true);
      controller.setGamepadInvertAxis("CS", true);
      assertTrue(controller.isGamepadAxisInverted("SH"));
      assertTrue(controller.isGamepadAxisInverted("CS"));

      Thread.sleep(60L);
      controller.analogActionPerformed(GameController.COMPONENT_INC_SH, 10.0f);
      assertEquals(0, controller.getCurrentPose().getShoulderHorizontal());

      // Button 0 normally opens clamp, but with CS inverted it should close clamp
      controller.digitalActionPerformed("Button 0", true);
      assertEquals(Clamp.MAX, controller.getCurrentPose().getClamp());

      // Button 1 with CS inverted should open clamp
      controller.digitalActionPerformed("Button 1", true);
      assertEquals(Clamp.MIN, controller.getCurrentPose().getClamp());
    } finally {
      controller.shutdown();
    }
  }

  @Test
  public void testSimulationModePersistenceDoesNotTrapRealConnection(@TempDir Path tempDir) throws Exception {
    Path confPath = tempDir.resolve("sim.conf.properties");
    ConfigurationStore store = new ConfigurationStore(confPath);
    SixDOFArmController c1 = new SixDOFArmController(null, null, null, store);
    try {
      c1.setSimulationMode(true);
      assertTrue(c1.isSimulationMode());
    } finally {
      c1.shutdown();
    }

    SixDOFArmController c2 = new SixDOFArmController(null, null, null, store);
    try {
      assertTrue(c2.isSimulationMode());
      c2.setSimulationMode(false);
      assertFalse(c2.isSimulationMode());
    } finally {
      c2.shutdown();
    }

    SixDOFArmController c3 = new SixDOFArmController(null, null, null, store);
    try {
      assertFalse(c3.isSimulationMode());
    } finally {
      c3.shutdown();
    }
  }
}
