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
 * <p>The {@code CollisionDetector} tests whether moving the robotic arm from
 * one position to another would cause a collision of the arm joints or clamp
 * tip with the base column or the plane on which the arm lies.</p>
 * 
 * <p>The {@code CollisionDetector} does not allow the wrist or clamp tip to go
 * at or below the plane where the robotic arm lies.</p>
 * 
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class CollisionDetector {

  /**
   * The height of the base (meters).
   */
  private double baseHeight = 0.135d;

  /**
   * The length of the shoulder link (meters).
   */
  private double shoulderLength = 0.105d;

  /**
   * The length of the elbow link (meters).
   */
  private double elbowLength = 0.100d;

  /**
   * The length of the clamp link (meters).
   */
  private double clampLength = 0.155d;

  /**
   * Default constructor.
   */
  public CollisionDetector() {
  }

  /**
   * Returns the height of the base.
   * @return The height of the base.
   */
  public double getBaseHeight() {
    return baseHeight;
  }

  /**
   * Sets the height of the base.
   * @param baseHeight The height of the base.
   */
  public void setBaseHeight(double baseHeight) {
    this.baseHeight = baseHeight;
  }

  /**
   * Returns the length of the shoulder.
   * @return The length of the shoulder.
   */
  public double getShoulderLength() {
    return shoulderLength;
  }

  /**
   * Sets the length of the shoulder.
   * @param shoulderLength The length of the shoulder.
   */
  public void setShoulderLength(double shoulderLength) {
    this.shoulderLength = shoulderLength;
  }

  /**
   * Returns the length of the elbow.
   * @return The length of the elbow.
   */
  public double getElbowLength() {
    return elbowLength;
  }

  /**
   * Sets the length of the elbow.
   * @param elbowLength The length of the elbow.
   */
  public void setElbowLength(double elbowLength) {
    this.elbowLength = elbowLength;
  }

  /**
   * Returns the length of the clamp.
   * @return The length of the clamp.
   */
  public double getClampLength() {
    return clampLength;
  }

  /**
   * Sets the length of the clamp.
   * @param clampLength The length of the clamp.
   */
  public void setClampLength(double clampLength) {
    this.clampLength = clampLength;
  }

  /**
   * Calculates the horizontal distance of the clamp's tip from the arm centre.
   * @param shDeg Shoulder vertical angle in degrees.
   * @param elDeg Elbow vertical angle in degrees.
   * @param wrDeg Wrist vertical angle in degrees.
   * @return The horizontal distance from the centre of the arm.
   */
  public double horizontalDistance(int shDeg, int elDeg, int wrDeg) {
    double shSin = Math.sin(Math.toRadians(shDeg));
    double elSin = Math.sin(Math.toRadians(shDeg + elDeg));
    double wrSin = Math.sin(Math.toRadians(shDeg + elDeg + wrDeg));

    return shoulderLength * shSin
            + elbowLength * elSin
            + clampLength * wrSin;
  }

  /**
   * Calculates the vertical height of the wrist joint above the support plane.
   * @param shDeg Shoulder vertical angle in degrees.
   * @param elDeg Elbow vertical angle in degrees.
   * @return The vertical height of the wrist joint.
   */
  public double wristVerticalDistance(int shDeg, int elDeg) {
    double shCos = Math.cos(Math.toRadians(shDeg));
    double elCos = Math.cos(Math.toRadians(shDeg + elDeg));

    return baseHeight
            + shoulderLength * shCos
            + elbowLength * elCos;
  }

  /**
   * Calculates the vertical distance of the clamp's tip from the support plane.
   * @param shDeg Shoulder vertical angle in degrees.
   * @param elDeg Elbow vertical angle in degrees.
   * @param wrDeg Wrist vertical angle in degrees.
   * @return The vertical distance of the clamp's tip from the support plane.
   */
  public double verticalDistance(int shDeg, int elDeg, int wrDeg) {
    double wrCos = Math.cos(Math.toRadians(shDeg + elDeg + wrDeg));
    return wristVerticalDistance(shDeg, elDeg) + clampLength * wrCos;
  }

  /**
   * Simulates moving the robotic arm from one pose to another and forecasts a
   * possible collision with the support plane or the base column.
   * @param shFrom Current shoulder vertical angle.
   * @param elFrom Current elbow vertical angle.
   * @param wrFrom Current wrist vertical angle.
   * @param shTo Target shoulder vertical angle.
   * @param elTo Target elbow vertical angle.
   * @param wrTo Target wrist vertical angle.
   * @return {@code true} if a collision is forecasted, {@code false} otherwise.
   */
  public boolean collision(
          int shFrom,
          int elFrom,
          int wrFrom,
          int shTo,
          int elTo,
          int wrTo
  ) {
    double wristVer = wristVerticalDistance(shTo, elTo);
    double ver = verticalDistance(shTo, elTo, wrTo);
    if (wristVer > 0.0d && ver > 0.0d) {
      double hor = horizontalDistance(shTo, elTo, wrTo);
      double prevHor = horizontalDistance(shFrom, elFrom, wrFrom);
      if (ver >= baseHeight
              || (hor >= 0.0d && prevHor >= 0.0d)
              || (hor < 0.0d && prevHor < 0.0d)) {
        return false;
      }
    }
    return true;
  }
}
