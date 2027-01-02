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

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless JUnit 5 tests for {@link VideoCanvas}.
 */
public class VideoCanvasTest {

  @Test
  public void testFrameCoalescingAndPaintComponent() {
    VideoCanvas canvas = new VideoCanvas();
    canvas.setSize(515, 386);

    BufferedImage frame1 = new BufferedImage(640, 480, BufferedImage.TYPE_3BYTE_BGR);
    BufferedImage frame2 = new BufferedImage(640, 480, BufferedImage.TYPE_3BYTE_BGR);

    canvas.setFrame(frame1);
    canvas.setFrame(frame2);
    assertSame(frame2, canvas.getLatestFrame());

    // Render into an off-screen surface (works in headless CI)
    BufferedImage target = new BufferedImage(515, 386, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g2d = target.createGraphics();
    try {
      assertDoesNotThrow(() -> canvas.paintComponent(g2d));
    } finally {
      g2d.dispose();
    }

    canvas.setFrame(null);
    assertNull(canvas.getLatestFrame());
  }
}
