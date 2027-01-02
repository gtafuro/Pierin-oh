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

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;

/**
 * Lightweight, hardware-accelerated Swing video surface with automatic
 * frame-coalescing backpressure.
 *
 * <p>Replaces the legacy {@code JLabel + Image.getScaledInstance() + ImageIcon}
 * approach: callers can push frames from a background capture thread via
 * {@link #setFrame(BufferedImage)} without allocating icons, triggering layout
 * passes, or overflowing the Swing EDT queue.</p>
 *
 * @since 1.1
 */
public class VideoCanvas extends JPanel {

  private final AtomicReference<BufferedImage> latestFrame = new AtomicReference<>();
  private final AtomicBoolean repaintPending = new AtomicBoolean(false);

  public VideoCanvas() {
    setOpaque(true);
    setDoubleBuffered(true);
    setBackground(Color.BLACK);
  }

  /**
   * Thread-safe frame update. If a previous repaint has not yet executed on the
   * EDT, the older frame is silently dropped so the canvas always displays the
   * most recent frame with minimal latency.
   *
   * @param frame The latest captured frame (or {@code null} to clear).
   */
  public void setFrame(BufferedImage frame) {
    latestFrame.set(frame);
    if (repaintPending.compareAndSet(false, true)) {
      repaint();
    }
  }

  /**
   * Returns the most recently queued frame.
   */
  public BufferedImage getLatestFrame() {
    return latestFrame.get();
  }

  @Override
  protected void paintComponent(Graphics g) {
    repaintPending.set(false);
    super.paintComponent(g);

    BufferedImage img = latestFrame.get();
    if (img == null) {
      return;
    }

    int panelW = getWidth();
    int panelH = getHeight();
    int imgW = img.getWidth();
    int imgH = img.getHeight();
    if (panelW <= 0 || panelH <= 0 || imgW <= 0 || imgH <= 0) {
      return;
    }

    // Preserve aspect ratio and center inside the canvas
    double scale = Math.min((double) panelW / imgW, (double) panelH / imgH);
    int drawW = (int) Math.round(imgW * scale);
    int drawH = (int) Math.round(imgH * scale);
    int x = (panelW - drawW) / 2;
    int y = (panelH - drawH) / 2;

    Graphics2D g2d = (Graphics2D) g;
    g2d.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION,
            RenderingHints.VALUE_INTERPOLATION_BILINEAR
    );
    g2d.drawImage(img, x, y, drawW, drawH, null);
  }
}
