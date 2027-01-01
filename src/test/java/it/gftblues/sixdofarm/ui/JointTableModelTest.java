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

import it.gftblues.sixdofarm.SixDOFArmConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link JointTableModel} torque and payload physics.
 */
public class JointTableModelTest {

  @Test
  public void testKgCmToNmAndMaxLiftableMassPhysics() {
    double g = SixDOFArmConfiguration.EARTH_GRAVITY;
    // 25 kg·cm = 2.45175 N·m; at 0.35 m lever arm lifts 25 / 35 = 0.714 kg
    assertEquals(2.45175d, JointTableModel.kgCmToNm(25.0d, g), 1e-4);
    assertEquals(0.71428d, JointTableModel.maxLiftableMassKg(25.0d, 0.35d, g), 1e-4);

    // MG996R: 9.4 kg·cm at 0.25 m lifts 9.4 / 25 = 0.376 kg
    assertEquals(0.376d, JointTableModel.maxLiftableMassKg(9.4d, 0.25d, g), 1e-4);
  }

  @Test
  public void testTableModelUpdatesDerivedCellsAndHandlesZeroLength() {
    JointTableModel model = new JointTableModel();
    model.setGravity(SixDOFArmConfiguration.EARTH_GRAVITY);
    model.setMass(0.5d);
    model.setLength(0.35d);
    model.setTorque(25.0d);

    assertEquals(0.71d, model.getMaxLiftableMass(), 1e-6);
    assertEquals(1.72d, model.getRequiredTorqueNm(), 1e-6);

    // Zero length must not throw or produce Infinity/NaN
    model.setLength(0.0d);
    assertEquals(0.0d, model.getMaxLiftableMass(), 1e-6);
    assertEquals(0.0d, model.getRequiredTorqueNm(), 1e-6);
  }
}
