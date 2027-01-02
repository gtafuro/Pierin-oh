package it.gftblues.sixdofarm.ui;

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
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless JUnit 5 tests for {@link ArmPreviewPanel}.
 */
public class ArmPreviewPanelTest {

  @Test
  public void testPreviewRendersHomeAndParkPosesHeadless() {
    CollisionDetector geom = new CollisionDetector();
    ArmPreviewPanel panel = new ArmPreviewPanel(geom);
    panel.setSize(500, 230);

    BufferedImage surface = new BufferedImage(500, 230, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2d = surface.createGraphics();
    try {
      panel.updatePose(ArmPose.HOME, geom);
      assertEquals(ArmPose.HOME, panel.getPose());
      assertDoesNotThrow(() -> panel.paintComponent(g2d));

      panel.updatePose(ArmPose.PARK, geom);
      assertEquals(ArmPose.PARK, panel.getPose());
      assertDoesNotThrow(() -> panel.paintComponent(g2d));
    } finally {
      g2d.dispose();
    }
  }
}
