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

import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link InverseKinematics}.
 */
public class InverseKinematicsTest {

  @Test
  public void testForwardAndInverseKinematicsRoundTrip() {
    CollisionDetector geom = new CollisionDetector();
    ArmPose targetPose = new ArmPose(30, 35, 45, 0, -20, 50);
    double[] xyz = InverseKinematics.forwardKinematics(targetPose, geom);
    double pitch = targetPose.getShoulderVertical()
            + targetPose.getElbowVertical()
            + targetPose.getWristVertical();

    Optional<ArmPose> solved = InverseKinematics.solve(
            xyz[0], xyz[1], xyz[2], pitch, ArmPose.HOME, geom
    );
    assertTrue(solved.isPresent(), "Expected reachable target pose to have an IK solution");

    double[] reached = InverseKinematics.forwardKinematics(solved.get(), geom);
    assertEquals(xyz[0], reached[0], 0.01d);
    assertEquals(xyz[1], reached[1], 0.01d);
    assertEquals(xyz[2], reached[2], 0.01d);
  }

  @Test
  public void testUnreachableTargetReturnsEmpty() {
    CollisionDetector geom = new CollisionDetector();
    Optional<ArmPose> solved = InverseKinematics.solve(
            1.5d, 1.5d, 0.2d, 90.0d, ArmPose.HOME, geom
    );
    assertTrue(solved.isEmpty());
  }

  @Test
  public void testBelowFloorTargetReturnsEmpty() {
    CollisionDetector geom = new CollisionDetector();
    Optional<ArmPose> solved = InverseKinematics.solve(
            0.0d, 0.20d, -0.05d, 180.0d, ArmPose.HOME, geom
    );
    assertTrue(solved.isEmpty());
  }
}
