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

import java.util.Optional;

/**
 * Analytical forward and inverse kinematics for the 6-DOF Pierin-oh! arm.
 *
 * <p>Coordinate frame (meters):
 * <ul>
 *   <li>{@code +Z}: vertically upward from the support plane</li>
 *   <li>{@code +Y}: forward in front of the arm when {@code SH = 0°}</li>
 *   <li>{@code +X}: to the right when {@code SH = +90°}</li>
 * </ul>
 * End-effector pitch {@code pitchDeg = SV + EV + WV} is measured from {@code +Z}
 * (0° = pointing straight up, 90° = horizontal outward, 180° = straight down).</p>
 *
 * @since 1.1
 */
public final class InverseKinematics {

  private InverseKinematics() {
  }

  /**
   * Computes the 3D position {@code (x, y, z)} of the clamp tip for a given pose.
   *
   * @param pose Joint angles.
   * @param geometry Arm link lengths and base height.
   * @return A 3-element array {@code {x, y, z}} in meters.
   */
  public static double[] forwardKinematics(ArmPose pose, CollisionDetector geometry) {
    double r = geometry.horizontalDistance(
            pose.getShoulderVertical(),
            pose.getElbowVertical(),
            pose.getWristVertical()
    );
    double z = geometry.verticalDistance(
            pose.getShoulderVertical(),
            pose.getElbowVertical(),
            pose.getWristVertical()
    );
    double azRad = Math.toRadians(pose.getShoulderHorizontal());
    double x = r * Math.sin(azRad);
    double y = r * Math.cos(azRad);
    return new double[]{x, y, z};
  }

  /**
   * Solves analytical inverse kinematics for a target 3D point {@code (x, y, z)}
   * and desired clamp pitch angle, validating joint limits and collision safety.
   *
   * @param x Target X coordinate in meters.
   * @param y Target Y coordinate in meters.
   * @param z Target Z height above the support plane in meters.
   * @param desiredPitchDeg Desired clamp pitch from vertical (+Z) in degrees.
   * @param currentPose Current pose (used for continuity and collision checking).
   * @param geometry Collision detector / arm link lengths.
   * @return An {@link Optional} containing the closest collision-free {@link ArmPose},
   *         or {@link Optional#empty()} if unreachable or unsafe.
   */
  public static Optional<ArmPose> solve(
          double x,
          double y,
          double z,
          double desiredPitchDeg,
          ArmPose currentPose,
          CollisionDetector geometry
  ) {
    ArmPose reference = currentPose != null ? currentPose : ArmPose.HOME;

    double radial = Math.hypot(x, y);
    double azDeg = (radial < 1e-9)
            ? reference.getShoulderHorizontal()
            : Math.toDegrees(Math.atan2(x, y));

    // If target lies behind the arm (|az| > 90°), mirror into negative radial reach
    double signedRadial = radial;
    double signedPitch = desiredPitchDeg;
    if (azDeg > 90.0d) {
      azDeg -= 180.0d;
      signedRadial = -radial;
      signedPitch = -desiredPitchDeg;
    } else if (azDeg < -90.0d) {
      azDeg += 180.0d;
      signedRadial = -radial;
      signedPitch = -desiredPitchDeg;
    }

    int shHor = (int) Math.round(azDeg);
    if (shHor < -90 || shHor > 90) {
      return Optional.empty();
    }

    double l1 = geometry.getShoulderLength();
    double l2 = geometry.getElbowLength();
    double l3 = geometry.getClampLength();
    double h0 = geometry.getBaseHeight();

    double pitchRad = Math.toRadians(signedPitch);
    double rw = signedRadial - l3 * Math.sin(pitchRad);
    double zw = (z - h0) - l3 * Math.cos(pitchRad);

    double dist = Math.hypot(rw, zw);
    double maxReach = l1 + l2;
    double minReach = Math.abs(l1 - l2);
    if (dist > maxReach + 1e-6 || dist < minReach - 1e-6 || dist < 1e-9) {
      return Optional.empty();
    }

    double cosEl = (dist * dist - l1 * l1 - l2 * l2) / (2.0d * l1 * l2);
    cosEl = Math.max(-1.0d, Math.min(1.0d, cosEl));
    double elAbsRad = Math.acos(cosEl);

    double[] elbowBranches = new double[]{elAbsRad, -elAbsRad};
    double alpha = Math.atan2(rw, zw);

    ArmPose best = null;
    int bestDistance = Integer.MAX_VALUE;

    for (double elRad : elbowBranches) {
      double beta = Math.atan2(l2 * Math.sin(elRad), l1 + l2 * Math.cos(elRad));
      double shRad = alpha - beta;

      double shDegRaw = normalizeDegrees(Math.toDegrees(shRad));
      double elDegRaw = normalizeDegrees(Math.toDegrees(elRad));
      double wrDegRaw = normalizeDegrees(signedPitch - (shDegRaw + elDegRaw));

      int sv = (int) Math.round(shDegRaw);
      int ev = (int) Math.round(elDegRaw);
      int wv = (int) Math.round(wrDegRaw);

      if (sv < -90 || sv > 90 || ev < -90 || ev > 90 || wv < -90 || wv > 90) {
        continue;
      }

      ArmPose candidate = new ArmPose(
              shHor,
              sv,
              ev,
              reference.getWristRotation(),
              wv,
              reference.getClamp()
      );

      if (geometry.collision(reference, candidate)) {
        continue;
      }

      int angularDist = reference.angularDistanceTo(candidate);
      if (angularDist < bestDistance) {
        bestDistance = angularDist;
        best = candidate;
      }
    }

    return Optional.ofNullable(best);
  }

  private static double normalizeDegrees(double deg) {
    double normalized = ((deg + 180.0d) % 360.0d + 360.0d) % 360.0d - 180.0d;
    return normalized;
  }
}
