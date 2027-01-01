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

/**
 * Forward-kinematics collision detector for the 6-DOF robotic arm.
 *
 * <p>Evaluates safety across the entire interpolated angular sweep from a
 * start pose to a target pose, checking:</p>
 * <ul>
 *   <li>Support-plane (floor) clearance with configurable {@code floorMargin}</li>
 *   <li>Base-column cylinder clearance with configurable {@code baseRadius}</li>
 *   <li>Clamp-segment intersection with the base column or shoulder link (self-collision)</li>
 * </ul>
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class CollisionDetector {

  private static final double SWEEP_STEP_DEGREES = 5.0d;
  private static final double EPS = 1e-9d;

  private double baseHeight = 0.135d;
  private double shoulderLength = 0.105d;
  private double elbowLength = 0.100d;
  private double clampLength = 0.155d;

  /**
   * Minimum vertical clearance above the support plane (meters).
   */
  private double floorMargin = 0.005d;

  /**
   * Half-width / radius of the base column cylinder (meters).
   */
  private double baseRadius = 0.035d;

  public CollisionDetector() {
  }

  public double getBaseHeight() {
    return baseHeight;
  }

  public void setBaseHeight(double baseHeight) {
    this.baseHeight = baseHeight;
  }

  public double getShoulderLength() {
    return shoulderLength;
  }

  public void setShoulderLength(double shoulderLength) {
    this.shoulderLength = shoulderLength;
  }

  public double getElbowLength() {
    return elbowLength;
  }

  public void setElbowLength(double elbowLength) {
    this.elbowLength = elbowLength;
  }

  public double getClampLength() {
    return clampLength;
  }

  public void setClampLength(double clampLength) {
    this.clampLength = clampLength;
  }

  public double getFloorMargin() {
    return floorMargin;
  }

  public void setFloorMargin(double floorMargin) {
    this.floorMargin = Math.max(0.0d, floorMargin);
  }

  public double getBaseRadius() {
    return baseRadius;
  }

  public void setBaseRadius(double baseRadius) {
    this.baseRadius = Math.max(0.0d, baseRadius);
  }

  /**
   * Calculates the horizontal distance of the clamp's tip from the arm centre.
   */
  public double horizontalDistance(int shDeg, int elDeg, int wrDeg) {
    return horizontalDistance((double) shDeg, (double) elDeg, (double) wrDeg);
  }

  public double horizontalDistance(double shDeg, double elDeg, double wrDeg) {
    double shSin = Math.sin(Math.toRadians(shDeg));
    double elSin = Math.sin(Math.toRadians(shDeg + elDeg));
    double wrSin = Math.sin(Math.toRadians(shDeg + elDeg + wrDeg));

    return shoulderLength * shSin
            + elbowLength * elSin
            + clampLength * wrSin;
  }

  /**
   * Calculates the vertical height of the wrist joint above the support plane.
   */
  public double wristVerticalDistance(int shDeg, int elDeg) {
    return wristVerticalDistance((double) shDeg, (double) elDeg);
  }

  public double wristVerticalDistance(double shDeg, double elDeg) {
    double shCos = Math.cos(Math.toRadians(shDeg));
    double elCos = Math.cos(Math.toRadians(shDeg + elDeg));

    return baseHeight
            + shoulderLength * shCos
            + elbowLength * elCos;
  }

  /**
   * Calculates the vertical distance of the clamp's tip from the support plane.
   */
  public double verticalDistance(int shDeg, int elDeg, int wrDeg) {
    return verticalDistance((double) shDeg, (double) elDeg, (double) wrDeg);
  }

  public double verticalDistance(double shDeg, double elDeg, double wrDeg) {
    double wrCos = Math.cos(Math.toRadians(shDeg + elDeg + wrDeg));
    return wristVerticalDistance(shDeg, elDeg) + clampLength * wrCos;
  }

  /**
   * Checks whether a single static pose collides with the floor, the base
   * column, or the shoulder link.
   */
  public boolean poseCollides(double shDeg, double elDeg, double wrDeg) {
    double shRad = Math.toRadians(shDeg);
    double elRad = Math.toRadians(shDeg + elDeg);
    double wrRad = Math.toRadians(shDeg + elDeg + wrDeg);

    double shR = 0.0d;
    double shZ = baseHeight;

    double elR = shoulderLength * Math.sin(shRad);
    double elZ = baseHeight + shoulderLength * Math.cos(shRad);

    double wrR = elR + elbowLength * Math.sin(elRad);
    double wrZ = elZ + elbowLength * Math.cos(elRad);

    double tipR = wrR + clampLength * Math.sin(wrRad);
    double tipZ = wrZ + clampLength * Math.cos(wrRad);

    // 1. Floor clearance for wrist and clamp tip
    if (wrZ <= floorMargin || tipZ <= floorMargin) {
      return true;
    }

    // 2. Base-column cylinder clearance (below shoulder pivot height)
    if (tipZ < baseHeight && Math.abs(tipR) < baseRadius) {
      return true;
    }
    if (wrZ < baseHeight && Math.abs(wrR) < baseRadius) {
      return true;
    }

    // 3. Clamp segment cutting through the base column (r = 0, z in [0, baseHeight])
    if (segmentsIntersect(wrR, wrZ, tipR, tipZ, 0.0d, 0.0d, 0.0d, baseHeight - EPS)) {
      return true;
    }

    // 4. Self-collision: clamp segment (wrist -> tip) intersecting shoulder link (shoulder -> elbow)
    if (segmentsIntersect(wrR, wrZ, tipR, tipZ, shR, shZ, elR, elZ)) {
      return true;
    }

    return false;
  }

  /**
   * Convenience overload operating on {@link ArmPose} instances.
   */
  public boolean collision(ArmPose from, ArmPose to) {
    return collision(
            from.getShoulderVertical(), from.getElbowVertical(), from.getWristVertical(),
            to.getShoulderVertical(), to.getElbowVertical(), to.getWristVertical()
    );
  }

  /**
   * Simulates moving the robotic arm along the interpolated trajectory from one
   * pose to another and forecasts any collision along the sweep.
   */
  public boolean collision(
          int shFrom,
          int elFrom,
          int wrFrom,
          int shTo,
          int elTo,
          int wrTo
  ) {
    int maxDelta = Math.max(
            Math.abs(shTo - shFrom),
            Math.max(Math.abs(elTo - elFrom), Math.abs(wrTo - wrFrom))
    );
    int steps = Math.max(1, (int) Math.ceil(maxDelta / SWEEP_STEP_DEGREES));

    double prevHor = horizontalDistance(shFrom, elFrom, wrFrom);
    for (int i = 1; i <= steps; i++) {
      double t = (double) i / (double) steps;
      double sh = shFrom + (shTo - shFrom) * t;
      double el = elFrom + (elTo - elFrom) * t;
      double wr = wrFrom + (wrTo - wrFrom) * t;

      if (poseCollides(sh, el, wr)) {
        return true;
      }

      double hor = horizontalDistance(sh, el, wr);
      double ver = verticalDistance(sh, el, wr);
      if (ver < baseHeight && ((prevHor < 0.0d && hor > 0.0d) || (prevHor > 0.0d && hor < 0.0d))) {
        return true;
      }
      prevHor = hor;
    }
    return false;
  }

  /**
   * 2D segment-segment intersection test (inclusive of endpoints).
   */
  static boolean segmentsIntersect(
          double ax, double ay, double bx, double by,
          double cx, double cy, double dx, double dy
  ) {
    double o1 = orientation(ax, ay, bx, by, cx, cy);
    double o2 = orientation(ax, ay, bx, by, dx, dy);
    double o3 = orientation(cx, cy, dx, dy, ax, ay);
    double o4 = orientation(cx, cy, dx, dy, bx, by);

    if ((o1 > EPS && o2 < -EPS || o1 < -EPS && o2 > EPS)
            && (o3 > EPS && o4 < -EPS || o3 < -EPS && o4 > EPS)) {
      return true;
    }
    if (Math.abs(o1) <= EPS && onSegment(ax, ay, cx, cy, bx, by)) {
      return true;
    }
    if (Math.abs(o2) <= EPS && onSegment(ax, ay, dx, dy, bx, by)) {
      return true;
    }
    if (Math.abs(o3) <= EPS && onSegment(cx, cy, ax, ay, dx, dy)) {
      return true;
    }
    if (Math.abs(o4) <= EPS && onSegment(cx, cy, bx, by, dx, dy)) {
      return true;
    }
    return false;
  }

  private static double orientation(double px, double py, double qx, double qy, double rx, double ry) {
    return (qy - py) * (rx - qx) - (qx - px) * (ry - qy);
  }

  private static boolean onSegment(double px, double py, double qx, double qy, double rx, double ry) {
    return qx <= Math.max(px, rx) + EPS && qx >= Math.min(px, rx) - EPS
            && qy <= Math.max(py, ry) + EPS && qy >= Math.min(py, ry) - EPS;
  }
}
