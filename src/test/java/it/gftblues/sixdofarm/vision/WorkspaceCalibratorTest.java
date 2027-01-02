package it.gftblues.sixdofarm.vision;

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
 * JUnit 5 tests for {@link WorkspaceCalibrator}.
 */
public class WorkspaceCalibratorTest {

  @Test
  public void testFourPointHomographyMapsCornersCenterAndResolvesPxMacros() {
    double[][] pixels = {
      {100.0, 100.0},
      {500.0, 100.0},
      {540.0, 340.0},
      { 60.0, 340.0}
    };
    double[][] world = WorkspaceCalibrator.DEFAULT_WORLD_CORNERS;

    WorkspaceCalibrator cal = WorkspaceCalibrator.fromFourPoints(pixels, world);
    assertNotNull(cal);

    for (int i = 0; i < 4; i++) {
      double[] mapped = cal.pixelToWorld(pixels[i][0], pixels[i][1]);
      assertEquals(world[i][0], mapped[0], 1e-6);
      assertEquals(world[i][1], mapped[1], 1e-6);
    }

    // Center X (u=300) should map symmetrically to x=0.0
    double[] midTop = cal.pixelToWorld(300.0, 100.0);
    assertEquals(0.0, midTop[0], 1e-5);
    assertEquals(0.29, midTop[1], 1e-5);

    // Deterministic px(u, v, z) macro replacement
    String script = "arm.goto(px(300, 100, 0.28), 90)\narm.goto(px(100, 100, 0.24), 90)\n";
    String resolved = cal.resolvePixelCalls(script);
    assertTrue(resolved.contains("vec3(0.0000, 0.2900, 0.2800)"), () -> "Actual: " + resolved);
    assertTrue(resolved.contains("vec3(-0.0600, 0.2900, 0.2400)"), () -> "Actual: " + resolved);

    // Serialization round-trip
    WorkspaceCalibrator restored = WorkspaceCalibrator.deserialize(cal.serialize());
    assertNotNull(restored);
    double[] restoredCorner = restored.pixelToWorld(540.0, 340.0);
    assertEquals(0.06, restoredCorner[0], 1e-4);
    assertEquals(0.24, restoredCorner[1], 1e-4);
  }

  @Test
  public void testCollinearPointsReturnNull() {
    double[][] collinear = {
      {0, 0}, {100, 0}, {200, 0}, {300, 0}
    };
    assertNull(WorkspaceCalibrator.fromFourPoints(collinear, WorkspaceCalibrator.DEFAULT_WORLD_CORNERS));
  }
}
