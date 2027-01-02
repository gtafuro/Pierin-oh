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

import java.util.Objects;

/**
 * Per-joint hardware calibration mapping logical angles (used in UI,
 * kinematics, and {@code .piho} scripts) to physical servo command angles.
 *
 * @since 1.1
 */
public final class JointCalibration {

  private final boolean inverted;
  private final int offsetDeg;
  private final int minDeg;
  private final int maxDeg;

  public JointCalibration(boolean inverted, int offsetDeg, int minDeg, int maxDeg) {
    if (minDeg > maxDeg) {
      throw new IllegalArgumentException("minDeg must be <= maxDeg");
    }
    this.inverted = inverted;
    this.offsetDeg = offsetDeg;
    this.minDeg = minDeg;
    this.maxDeg = maxDeg;
  }

  public boolean isInverted() {
    return inverted;
  }

  public int getOffsetDeg() {
    return offsetDeg;
  }

  public int getMinDeg() {
    return minDeg;
  }

  public int getMaxDeg() {
    return maxDeg;
  }

  /**
   * Maps a logical angle into a calibrated, bounds-clamped hardware servo angle.
   * @param logicalDeg Logical angle in degrees.
   * @return Physical servo angle in degrees.
   */
  public int toServoAngle(int logicalDeg) {
    int clampedLogical = Math.max(minDeg, Math.min(maxDeg, logicalDeg));
    int signed = inverted ? -clampedLogical : clampedLogical;
    int shifted = signed + offsetDeg;
    return Math.max(minDeg, Math.min(maxDeg, shifted));
  }

  /**
   * Maps a physical servo angle back to a logical angle.
   * @param servoDeg Physical servo angle in degrees.
   * @return Logical angle in degrees.
   */
  public int toLogicalAngle(int servoDeg) {
    int unshifted = servoDeg - offsetDeg;
    int logical = inverted ? -unshifted : unshifted;
    return Math.max(minDeg, Math.min(maxDeg, logical));
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof JointCalibration)) {
      return false;
    }
    JointCalibration other = (JointCalibration) obj;
    return inverted == other.inverted
            && offsetDeg == other.offsetDeg
            && minDeg == other.minDeg
            && maxDeg == other.maxDeg;
  }

  @Override
  public int hashCode() {
    return Objects.hash(inverted, offsetDeg, minDeg, maxDeg);
  }
}
