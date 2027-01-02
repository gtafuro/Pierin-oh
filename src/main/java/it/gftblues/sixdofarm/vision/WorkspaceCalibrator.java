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

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic 2D projective homography calibrator mapping camera pixel
 * coordinates {@code (u, v)} on the work surface to physical robot coordinates
 * {@code (x, y)} in meters.
 *
 * <p>Solved in pure Java using an 8x8 linear system with partial pivoting so it
 * requires no native libraries and is 100% deterministic and unit-testable.</p>
 *
 * @since 2.0
 */
public final class WorkspaceCalibrator {

  /**
   * Default reachable table corners (TL, TR, BR, BL) in meters for Pierin-oh!
   * with {@code pitch = 90°} and default link dimensions.
   */
  public static final double[][] DEFAULT_WORLD_CORNERS = {
    {-0.06d, 0.29d},
    { 0.06d, 0.29d},
    { 0.06d, 0.24d},
    {-0.06d, 0.24d}
  };

  private static final Pattern PX_CALL_PATTERN = Pattern.compile(
          "\\bpx\\s*\\(\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*,\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*,\\s*([-+]?\\d+(?:\\.\\d+)?)\\s*\\)"
  );

  private final double[][] pixelCorners;
  private final double[][] worldCorners;
  private final double[] homography; // row-major 3x3, h[8] = 1.0

  private WorkspaceCalibrator(double[][] pixelCorners, double[][] worldCorners, double[] homography) {
    this.pixelCorners = copyPairs(pixelCorners);
    this.worldCorners = copyPairs(worldCorners);
    this.homography = Arrays.copyOf(homography, 9);
  }

  /**
   * Computes a projective homography from 4 pixel corners to 4 world corners (meters).
   *
   * @param pixelCorners 4 pairs {@code {u, v}} in pixels (TL, TR, BR, BL).
   * @param worldCorners 4 pairs {@code {x, y}} in meters (TL, TR, BR, BL).
   * @return A calibrated {@link WorkspaceCalibrator}, or {@code null} if degenerate.
   */
  public static WorkspaceCalibrator fromFourPoints(double[][] pixelCorners, double[][] worldCorners) {
    if (pixelCorners == null || worldCorners == null
            || pixelCorners.length != 4 || worldCorners.length != 4) {
      return null;
    }
    double[][] a = new double[8][8];
    double[] b = new double[8];

    for (int i = 0; i < 4; i++) {
      if (pixelCorners[i] == null || pixelCorners[i].length != 2
              || worldCorners[i] == null || worldCorners[i].length != 2) {
        return null;
      }
      double u = pixelCorners[i][0];
      double v = pixelCorners[i][1];
      double x = worldCorners[i][0];
      double y = worldCorners[i][1];
      if (!Double.isFinite(u) || !Double.isFinite(v) || !Double.isFinite(x) || !Double.isFinite(y)) {
        return null;
      }

      int r1 = 2 * i;
      int r2 = r1 + 1;

      a[r1][0] = u;
      a[r1][1] = v;
      a[r1][2] = 1.0d;
      a[r1][3] = 0.0d;
      a[r1][4] = 0.0d;
      a[r1][5] = 0.0d;
      a[r1][6] = -u * x;
      a[r1][7] = -v * x;
      b[r1] = x;

      a[r2][0] = 0.0d;
      a[r2][1] = 0.0d;
      a[r2][2] = 0.0d;
      a[r2][3] = u;
      a[r2][4] = v;
      a[r2][5] = 1.0d;
      a[r2][6] = -u * y;
      a[r2][7] = -v * y;
      b[r2] = y;
    }

    double[] sol = solveLinearSystem(a, b);
    if (sol == null) {
      return null;
    }
    double[] h = new double[9];
    System.arraycopy(sol, 0, h, 0, 8);
    h[8] = 1.0d;
    return new WorkspaceCalibrator(pixelCorners, worldCorners, h);
  }

  /**
   * Maps a camera pixel {@code (u, v)} to table coordinates {@code {x, y}} in meters.
   */
  public double[] pixelToWorld(double u, double v) {
    double denom = homography[6] * u + homography[7] * v + homography[8];
    if (Math.abs(denom) < 1e-12) {
      return new double[]{0.0d, 0.27d};
    }
    double x = (homography[0] * u + homography[1] * v + homography[2]) / denom;
    double y = (homography[3] * u + homography[4] * v + homography[5]) / denom;
    return new double[]{x, y};
  }

  /**
   * Deterministically replaces every {@code px(u, v, z)} macro in a generated
   * {@code .piho} script with the calibrated {@code vec3(x, y, z)} expression.
   */
  public String resolvePixelCalls(String script) {
    if (script == null || script.isEmpty()) {
      return script;
    }
    Matcher matcher = PX_CALL_PATTERN.matcher(script);
    StringBuffer sb = new StringBuffer();
    while (matcher.find()) {
      double u = Double.parseDouble(matcher.group(1));
      double v = Double.parseDouble(matcher.group(2));
      double z = Double.parseDouble(matcher.group(3));
      double[] xy = pixelToWorld(u, v);
      double xClean = Math.abs(xy[0]) < 5e-5 ? 0.0d : xy[0];
      double yClean = Math.abs(xy[1]) < 5e-5 ? 0.0d : xy[1];
      double zClean = Math.abs(z) < 5e-5 ? 0.0d : z;
      String replacement = String.format(Locale.US, "vec3(%.4f, %.4f, %.4f)", xClean, yClean, zClean);
      matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    matcher.appendTail(sb);
    return sb.toString();
  }

  public double[][] getPixelCorners() {
    return copyPairs(pixelCorners);
  }

  public double[][] getWorldCorners() {
    return copyPairs(worldCorners);
  }

  /**
   * Serializes the 4 pixel and 4 world corners as a compact CSV string for properties storage.
   */
  public String serialize() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 4; i++) {
      if (i > 0) {
        sb.append(';');
      }
      sb.append(String.format(Locale.US, "%.2f,%.2f=%.4f,%.4f",
              pixelCorners[i][0], pixelCorners[i][1],
              worldCorners[i][0], worldCorners[i][1]));
    }
    return sb.toString();
  }

  /**
   * Deserializes a calibrator previously produced by {@link #serialize()}.
   */
  public static WorkspaceCalibrator deserialize(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String[] parts = raw.trim().split(";");
    if (parts.length != 4) {
      return null;
    }
    double[][] px = new double[4][2];
    double[][] wd = new double[4][2];
    try {
      for (int i = 0; i < 4; i++) {
        String[] sides = parts[i].split("=");
        if (sides.length != 2) {
          return null;
        }
        String[] p = sides[0].split(",");
        String[] w = sides[1].split(",");
        if (p.length != 2 || w.length != 2) {
          return null;
        }
        px[i][0] = Double.parseDouble(p[0].trim());
        px[i][1] = Double.parseDouble(p[1].trim());
        wd[i][0] = Double.parseDouble(w[0].trim());
        wd[i][1] = Double.parseDouble(w[1].trim());
      }
      return fromFourPoints(px, wd);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static double[][] copyPairs(double[][] src) {
    double[][] out = new double[src.length][2];
    for (int i = 0; i < src.length; i++) {
      out[i][0] = src[i][0];
      out[i][1] = src[i][1];
    }
    return out;
  }

  private static double[] solveLinearSystem(double[][] matrix, double[] rhs) {
    int n = rhs.length;
    double[][] m = new double[n][n + 1];
    for (int i = 0; i < n; i++) {
      System.arraycopy(matrix[i], 0, m[i], 0, n);
      m[i][n] = rhs[i];
    }

    for (int col = 0; col < n; col++) {
      int pivot = col;
      double maxAbs = Math.abs(m[col][col]);
      for (int row = col + 1; row < n; row++) {
        double abs = Math.abs(m[row][col]);
        if (abs > maxAbs) {
          maxAbs = abs;
          pivot = row;
        }
      }
      if (maxAbs < 1e-12) {
        return null;
      }
      if (pivot != col) {
        double[] tmp = m[col];
        m[col] = m[pivot];
        m[pivot] = tmp;
      }

      double diag = m[col][col];
      for (int j = col; j <= n; j++) {
        m[col][j] /= diag;
      }
      for (int row = 0; row < n; row++) {
        if (row == col) {
          continue;
        }
        double factor = m[row][col];
        if (Math.abs(factor) > 1e-15) {
          for (int j = col; j <= n; j++) {
            m[row][j] -= factor * m[col][j];
          }
        }
      }
    }

    double[] sol = new double[n];
    for (int i = 0; i < n; i++) {
      sol[i] = m[i][n];
    }
    return sol;
  }
}
