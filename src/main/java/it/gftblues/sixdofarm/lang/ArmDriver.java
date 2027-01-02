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

/**
 * Abstraction bridging {@link PihoInterpreter} to either the live
 * {@code SixDOFArmController} or a sandboxed {@link VirtualArmDriver} for
 * dry-run verification.
 *
 * @since 2.0
 */
public interface ArmDriver {

  ArmPose getCurrentPose();

  CollisionDetector getGeometry();

  boolean moveShoulderHorizontal(int deg);

  boolean moveShoulderVertical(int deg);

  boolean moveElbowVertical(int deg);

  boolean rotateWrist(int deg);

  boolean moveWristVertical(int deg);

  boolean setClamp(int deg);

  boolean openClamp();

  boolean closeClamp();

  boolean moveToPose(ArmPose pose);

  boolean moveToCartesian(double x, double y, double z, double pitchDeg);

  void setSpeed(int speedPercent);

  void relax();

  void stop();
}
