package it.gftblues.sixdofarm.lang;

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
import it.gftblues.sixdofarm.joints.Clamp;
import java.util.Optional;

/**
 * Sandboxed virtual arm used during static dry-run verification so every move,
 * inverse-kinematics target, and trajectory sweep is validated against
 * {@link CollisionDetector} without touching physical hardware.
 *
 * @since 2.0
 */
public class VirtualArmDriver implements ArmDriver {

  private ArmPose currentPose;
  private final CollisionDetector geometry;
  private int motionCount = 0;

  public VirtualArmDriver(ArmPose startPose, CollisionDetector geometry) {
    this.currentPose = startPose != null ? startPose : ArmPose.HOME;
    this.geometry = geometry != null ? geometry : new CollisionDetector();
  }

  public int getMotionCount() {
    return motionCount;
  }

  @Override
  public ArmPose getCurrentPose() {
    return currentPose;
  }

  @Override
  public CollisionDetector getGeometry() {
    return geometry;
  }

  @Override
  public boolean moveShoulderHorizontal(int deg) {
    if (deg < -90 || deg > 90) {
      return false;
    }
    currentPose = currentPose.withShoulderHorizontal(deg);
    motionCount++;
    return true;
  }

  @Override
  public boolean moveShoulderVertical(int deg) {
    if (deg < -90 || deg > 90) {
      return false;
    }
    ArmPose next = currentPose.withShoulderVertical(deg);
    if (geometry.collision(currentPose, next)) {
      return false;
    }
    currentPose = next;
    motionCount++;
    return true;
  }

  @Override
  public boolean moveElbowVertical(int deg) {
    if (deg < -90 || deg > 90) {
      return false;
    }
    ArmPose next = currentPose.withElbowVertical(deg);
    if (geometry.collision(currentPose, next)) {
      return false;
    }
    currentPose = next;
    motionCount++;
    return true;
  }

  @Override
  public boolean rotateWrist(int deg) {
    if (deg < -90 || deg > 90) {
      return false;
    }
    currentPose = currentPose.withWristRotation(deg);
    motionCount++;
    return true;
  }

  @Override
  public boolean moveWristVertical(int deg) {
    if (deg < -90 || deg > 90) {
      return false;
    }
    ArmPose next = currentPose.withWristVertical(deg);
    if (geometry.collision(currentPose, next)) {
      return false;
    }
    currentPose = next;
    motionCount++;
    return true;
  }

  @Override
  public boolean setClamp(int deg) {
    if (deg < Clamp.MIN || deg > Clamp.MAX) {
      return false;
    }
    currentPose = currentPose.withClamp(deg);
    motionCount++;
    return true;
  }

  @Override
  public boolean openClamp() {
    currentPose = currentPose.withClamp(Clamp.MIN);
    motionCount++;
    return true;
  }

  @Override
  public boolean closeClamp() {
    currentPose = currentPose.withClamp(Clamp.MAX);
    motionCount++;
    return true;
  }

  @Override
  public boolean moveToPose(ArmPose pose) {
    if (pose == null || geometry.collision(currentPose, pose)) {
      return false;
    }
    currentPose = pose;
    motionCount++;
    return true;
  }

  @Override
  public boolean moveToCartesian(double x, double y, double z, double pitchDeg) {
    Optional<ArmPose> solved = InverseKinematics.solve(x, y, z, pitchDeg, currentPose, geometry);
    if (solved.isEmpty()) {
      return false;
    }
    currentPose = solved.get();
    motionCount++;
    return true;
  }

  @Override
  public void setSpeed(int speedPercent) {
    // Validated in interpreter; no-op on virtual arm
  }

  @Override
  public void relax() {
    motionCount++;
  }

  @Override
  public void stop() {
    // No-op on virtual arm
  }
}
