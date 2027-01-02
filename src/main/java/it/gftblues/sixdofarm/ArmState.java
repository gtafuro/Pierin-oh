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

import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe holder for the current logical {@link ArmPose}.
 *
 * @since 1.1
 */
public class ArmState {

  private final AtomicReference<ArmPose> currentPose;

  public ArmState() {
    this(ArmPose.HOME);
  }

  public ArmState(ArmPose initialPose) {
    this.currentPose = new AtomicReference<>(initialPose != null ? initialPose : ArmPose.HOME);
  }

  public ArmPose getPose() {
    return currentPose.get();
  }

  public void setPose(ArmPose pose) {
    if (pose != null) {
      currentPose.set(pose);
    }
  }

  public ArmPose updateShoulderHorizontal(int deg) {
    return currentPose.updateAndGet(p -> p.withShoulderHorizontal(deg));
  }

  public ArmPose updateShoulderVertical(int deg) {
    return currentPose.updateAndGet(p -> p.withShoulderVertical(deg));
  }

  public ArmPose updateElbowVertical(int deg) {
    return currentPose.updateAndGet(p -> p.withElbowVertical(deg));
  }

  public ArmPose updateWristRotation(int deg) {
    return currentPose.updateAndGet(p -> p.withWristRotation(deg));
  }

  public ArmPose updateWristVertical(int deg) {
    return currentPose.updateAndGet(p -> p.withWristVertical(deg));
  }

  public ArmPose updateClamp(int deg) {
    return currentPose.updateAndGet(p -> p.withClamp(deg));
  }
}
