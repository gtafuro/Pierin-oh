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
import it.gftblues.sixdofarm.InverseKinematics;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Locale;
import javax.swing.JPanel;

/**
 * Live 2D Digital Twin preview of the 6-DOF robotic arm showing:
 * <ul>
 *   <li>Side elevation (profile plane) with support floor, base column, and links</li>
 *   <li>Top-down azimuth dial ({@code SH}) and clamp aperture readout</li>
 *   <li>Real-time Cartesian tip coordinates {@code (X, Y, Z)} in millimeters</li>
 * </ul>
 *
 * @since 1.1
 */
public class ArmPreviewPanel extends JPanel {

  private volatile ArmPose pose = ArmPose.HOME;
  private volatile CollisionDetector geometry;

  public ArmPreviewPanel(CollisionDetector geometry) {
    this.geometry = geometry != null ? geometry : new CollisionDetector();
    setOpaque(true);
    setBackground(new Color(24, 28, 36));
    setPreferredSize(new Dimension(500, 230));
  }

  public void updatePose(ArmPose pose, CollisionDetector geometry) {
    if (pose != null) {
      this.pose = pose;
    }
    if (geometry != null) {
      this.geometry = geometry;
    }
    repaint();
  }

  public ArmPose getPose() {
    return pose;
  }

  @Override
  protected void paintComponent(Graphics g) {
    super.paintComponent(g);
    Graphics2D g2 = (Graphics2D) g.create();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

      int w = getWidth();
      int h = getHeight();
      if (w <= 0 || h <= 0) {
        return;
      }

      ArmPose p = this.pose;
      CollisionDetector geom = this.geometry;

      double maxReach = geom.getBaseHeight()
              + geom.getShoulderLength()
              + geom.getElbowLength()
              + geom.getClampLength();
      int sideW = (int) (w * 0.68);
      int floorY = h - 26;
      int originX = sideW / 2;
      double scale = Math.min((sideW * 0.45) / maxReach, (floorY - 20.0) / maxReach);

      // Floor line
      g2.setColor(new Color(90, 100, 115));
      g2.setStroke(new BasicStroke(2f));
      g2.drawLine(12, floorY, sideW - 12, floorY);

      // Base column cylinder outline
      int basePxH = (int) Math.round(geom.getBaseHeight() * scale);
      int basePxR = Math.max(6, (int) Math.round(geom.getBaseRadius() * scale));
      g2.setColor(new Color(217, 165, 42, 160));
      g2.fillRect(originX - basePxR, floorY - basePxH, basePxR * 2, basePxH);
      g2.setColor(new Color(240, 195, 70));
      g2.drawRect(originX - basePxR, floorY - basePxH, basePxR * 2, basePxH);

      // Forward kinematics joint coordinates in (r, z)
      double shRad = Math.toRadians(p.getShoulderVertical());
      double elRad = Math.toRadians(p.getShoulderVertical() + p.getElbowVertical());
      double wrRad = Math.toRadians(p.getShoulderVertical() + p.getElbowVertical() + p.getWristVertical());

      double shR = 0.0d;
      double shZ = geom.getBaseHeight();
      double elR = geom.getShoulderLength() * Math.sin(shRad);
      double elZ = shZ + geom.getShoulderLength() * Math.cos(shRad);
      double wrR = elR + geom.getElbowLength() * Math.sin(elRad);
      double wrZ = elZ + geom.getElbowLength() * Math.cos(elRad);
      double tipR = wrR + geom.getClampLength() * Math.sin(wrRad);
      double tipZ = wrZ + geom.getClampLength() * Math.cos(wrRad);

      int x0 = originX + (int) Math.round(shR * scale);
      int y0 = floorY - (int) Math.round(shZ * scale);
      int x1 = originX + (int) Math.round(elR * scale);
      int y1 = floorY - (int) Math.round(elZ * scale);
      int x2 = originX + (int) Math.round(wrR * scale);
      int y2 = floorY - (int) Math.round(wrZ * scale);
      int x3 = originX + (int) Math.round(tipR * scale);
      int y3 = floorY - (int) Math.round(tipZ * scale);

      // Links
      g2.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(new Color(235, 87, 87));   // Shoulder
      g2.drawLine(x0, y0, x1, y1);
      g2.setColor(new Color(76, 209, 128));  // Elbow
      g2.drawLine(x1, y1, x2, y2);
      g2.setColor(new Color(86, 178, 255));  // Wrist + Clamp
      g2.drawLine(x2, y2, x3, y3);

      // Joint pins
      g2.setColor(Color.WHITE);
      drawJointDot(g2, x0, y0, 4);
      drawJointDot(g2, x1, y1, 4);
      drawJointDot(g2, x2, y2, 4);
      g2.setColor(new Color(255, 220, 90));
      drawJointDot(g2, x3, y3, 4);

      // Top-down azimuth dial on the right
      int dialCx = sideW + (w - sideW) / 2;
      int dialCy = Math.min(h / 2 - 12, 78);
      int dialR = Math.max(28, Math.min((w - sideW) / 2 - 18, 46));
      g2.setStroke(new BasicStroke(1.5f));
      g2.setColor(new Color(90, 100, 115));
      g2.drawOval(dialCx - dialR, dialCy - dialR, dialR * 2, dialR * 2);

      double azRad = Math.toRadians(p.getShoulderHorizontal());
      int dx = (int) Math.round(dialR * 0.85 * Math.sin(azRad));
      int dy = (int) Math.round(dialR * 0.85 * Math.cos(azRad));
      g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(new Color(86, 178, 255));
      g2.drawLine(dialCx, dialCy, dialCx + dx, dialCy - dy);
      g2.setColor(Color.WHITE);
      drawJointDot(g2, dialCx, dialCy, 3);

      // Telemetry HUD
      double[] xyz = InverseKinematics.forwardKinematics(p, geom);
      g2.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
      g2.setColor(new Color(210, 220, 232));
      g2.drawString(String.format(Locale.US, "Side Profile  SH=%d° SV=%d° EV=%d° WV=%d°",
              p.getShoulderHorizontal(), p.getShoulderVertical(),
              p.getElbowVertical(), p.getWristVertical()), 10, 16);

      int infoX = sideW + 8;
      int infoY = dialCy + dialR + 18;
      g2.drawString(String.format(Locale.US, "Azimuth: %d°", p.getShoulderHorizontal()), infoX, infoY);
      g2.drawString(String.format(Locale.US, "WR:%d° CS:%d°", p.getWristRotation(), p.getClamp()), infoX, infoY + 15);
      g2.drawString(String.format(Locale.US, "X: %+.0f mm", xyz[0] * 1000.0), infoX, infoY + 32);
      g2.drawString(String.format(Locale.US, "Y: %+.0f mm", xyz[1] * 1000.0), infoX, infoY + 46);
      g2.drawString(String.format(Locale.US, "Z: %+.0f mm", xyz[2] * 1000.0), infoX, infoY + 60);
    } finally {
      g2.dispose();
    }
  }

  private static void drawJointDot(Graphics2D g2, int x, int y, int r) {
    g2.fillOval(x - r, y - r, r * 2, r * 2);
  }
}
