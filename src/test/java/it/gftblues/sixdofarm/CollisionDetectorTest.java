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

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link CollisionDetector}.
 */
public class CollisionDetectorTest {

  @Test
  public void testUprightPositionHasFullHeightAndZeroHorizontalOffset() {
    CollisionDetector cd = new CollisionDetector();
    double expectedHeight = cd.getBaseHeight()
            + cd.getShoulderLength()
            + cd.getElbowLength()
            + cd.getClampLength();

    assertEquals(expectedHeight, cd.verticalDistance(0, 0, 0), 1e-6);
    assertEquals(0.0d, cd.horizontalDistance(0, 0, 0), 1e-6);
    assertFalse(cd.collision(0, 0, 0, 0, 0, 0));
  }

  @Test
  public void testDetectsFloorCollision() {
    CollisionDetector cd = new CollisionDetector();
    // Pointing straight down from horizontal shoulder/elbow drives tip below table
    assertTrue(cd.verticalDistance(90, 90, 0) < 0.0d);
    assertTrue(cd.collision(0, 0, 0, 90, 90, 0));
  }

  @Test
  public void testDetectsBaseColumnCrossingBelowBaseHeight() {
    CollisionDetector cd = new CollisionDetector();
    // Start on positive horizontal side below base height, attempt crossing to negative side below base height
    assertTrue(cd.collision(90, 45, 45, -90, -45, -45));
  }

  @Test
  public void testSafeReachAbovePlaneAllowed() {
    CollisionDetector cd = new CollisionDetector();
    assertFalse(cd.collision(0, 0, 0, 45, 45, 0));
    assertTrue(cd.verticalDistance(45, 45, 0) > 0.0d);
  }

  @Test
  public void testGeometrySettersAffectCalculations() {
    CollisionDetector cd = new CollisionDetector();
    cd.setBaseHeight(0.200d);
    cd.setShoulderLength(0.150d);
    cd.setElbowLength(0.120d);
    cd.setClampLength(0.100d);

    assertEquals(0.570d, cd.verticalDistance(0, 0, 0), 1e-6);
    assertEquals(0.370d, cd.horizontalDistance(90, 0, 0), 1e-6);
  }

  @Test
  public void testBaseCylinderAndFloorMarginEnforcement() {
    CollisionDetector cd = new CollisionDetector();
    cd.setFloorMargin(0.050d);
    // (90, 90, -90) puts tip at z = 0.035m, which violates a 5cm floor margin
    assertTrue(cd.poseCollides(90, 90, -90));

    // Segment intersection helper detects crossing segments and ignores parallel ones
    assertTrue(CollisionDetector.segmentsIntersect(0, 0, 1, 1, 0, 1, 1, 0));
    assertFalse(CollisionDetector.segmentsIntersect(0, 0, 1, 0, 0, 1, 1, 1));
  }

  @Test
  public void testSweepDetectsMidTrajectoryCollision() {
    CollisionDetector cd = new CollisionDetector();
    // Both endpoints (sv=45, ev=90, wr=-90) and (sv=-45, ev=90, wr=-90) are safe,
    // while sweeping (90, 75, -90) -> (90, 75, 90) dips below floor along the sweep.
    assertTrue(cd.collision(90, 75, -90, 90, 75, 90));
  }
}
