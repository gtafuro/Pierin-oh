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

import it.gftblues.sixdofarm.joints.Clamp;
import java.util.Objects;

/**
 * Immutable snapshot of all 6 joint angles of the robotic arm.
 *
 * @since 1.1
 */
public final class ArmPose {

  /**
   * Upright home pose.
   */
  public static final ArmPose HOME = new ArmPose(0, 0, 0, 0, 0, (Clamp.MIN + Clamp.MAX) / 2);

  /**
   * Compact folded parking pose used before power-off / disconnect.
   */
  public static final ArmPose PARK = new ArmPose(0, 60, 60, 0, -60, Clamp.MIN);

  private final int shoulderHorizontal;
  private final int shoulderVertical;
  private final int elbowVertical;
  private final int wristRotation;
  private final int wristVertical;
  private final int clamp;

  public ArmPose(
          int shoulderHorizontal,
          int shoulderVertical,
          int elbowVertical,
          int wristRotation,
          int wristVertical,
          int clamp
  ) {
    this.shoulderHorizontal = clampRange(shoulderHorizontal, -90, 90);
    this.shoulderVertical = clampRange(shoulderVertical, -90, 90);
    this.elbowVertical = clampRange(elbowVertical, -90, 90);
    this.wristRotation = clampRange(wristRotation, -90, 90);
    this.wristVertical = clampRange(wristVertical, -90, 90);
    this.clamp = clampRange(clamp, Clamp.MIN, Clamp.MAX);
  }

  private static int clampRange(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }

  public int getShoulderHorizontal() {
    return shoulderHorizontal;
  }

  public int getShoulderVertical() {
    return shoulderVertical;
  }

  public int getElbowVertical() {
    return elbowVertical;
  }

  public int getWristRotation() {
    return wristRotation;
  }

  public int getWristVertical() {
    return wristVertical;
  }

  public int getClamp() {
    return clamp;
  }

  public ArmPose withShoulderHorizontal(int deg) {
    return new ArmPose(deg, shoulderVertical, elbowVertical, wristRotation, wristVertical, clamp);
  }

  public ArmPose withShoulderVertical(int deg) {
    return new ArmPose(shoulderHorizontal, deg, elbowVertical, wristRotation, wristVertical, clamp);
  }

  public ArmPose withElbowVertical(int deg) {
    return new ArmPose(shoulderHorizontal, shoulderVertical, deg, wristRotation, wristVertical, clamp);
  }

  public ArmPose withWristRotation(int deg) {
    return new ArmPose(shoulderHorizontal, shoulderVertical, elbowVertical, deg, wristVertical, clamp);
  }

  public ArmPose withWristVertical(int deg) {
    return new ArmPose(shoulderHorizontal, shoulderVertical, elbowVertical, wristRotation, deg, clamp);
  }

  public ArmPose withClamp(int deg) {
    return new ArmPose(shoulderHorizontal, shoulderVertical, elbowVertical, wristRotation, wristVertical, deg);
  }

  /**
   * Computes an L1 angular distance between two poses (useful for picking the
   * nearest inverse-kinematics branch).
   * @param other Another pose.
   * @return Sum of absolute degree differences across all 6 joints.
   */
  public int angularDistanceTo(ArmPose other) {
    return Math.abs(shoulderHorizontal - other.shoulderHorizontal)
            + Math.abs(shoulderVertical - other.shoulderVertical)
            + Math.abs(elbowVertical - other.elbowVertical)
            + Math.abs(wristRotation - other.wristRotation)
            + Math.abs(wristVertical - other.wristVertical)
            + Math.abs(clamp - other.clamp);
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof ArmPose)) {
      return false;
    }
    ArmPose other = (ArmPose) obj;
    return shoulderHorizontal == other.shoulderHorizontal
            && shoulderVertical == other.shoulderVertical
            && elbowVertical == other.elbowVertical
            && wristRotation == other.wristRotation
            && wristVertical == other.wristVertical
            && clamp == other.clamp;
  }

  @Override
  public int hashCode() {
    return Objects.hash(
            shoulderHorizontal,
            shoulderVertical,
            elbowVertical,
            wristRotation,
            wristVertical,
            clamp
    );
  }

  @Override
  public String toString() {
    return String.format(
            "ArmPose[SH=%d, SV=%d, EV=%d, WR=%d, WV=%d, CS=%d]",
            shoulderHorizontal, shoulderVertical, elbowVertical,
            wristRotation, wristVertical, clamp
    );
  }
}
