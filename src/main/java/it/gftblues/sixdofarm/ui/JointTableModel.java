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

import javax.swing.table.DefaultTableModel;

/**
 * Table model for the joint torque / payload calculations in the Maths tab.
 *
 * <p>Servo stall torque ratings (column 2, row 2) are entered in {@code kg·cm}
 * as published in RC servo datasheets (e.g. 25 kg·cm for the shoulder servo,
 * 9.4 kg·cm for MG996R). Required torque (column 1, row 2) is calculated in
 * {@code N·m} and maximum liftable mass (column 2, row 0) converts {@code kg·cm}
 * to {@code N·m} via {@code torqueKgCm * gravity / 100}.</p>
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class JointTableModel extends DefaultTableModel {

  private double gravity = 9.807d;
  private boolean recalculating = false;
  private Runnable onRecalculate = null;

  public JointTableModel() {
    super(
      new Object[][] {
        {
          SixDOFArmResources.getString("JointTableModelMass"),
          0.0d,
          0.0d,
          SixDOFArmResources.getString("JointTableModelKg")
        },
        {
          SixDOFArmResources.getString("JointTableModelLength"),
          0.0d,
          0.0d,
          SixDOFArmResources.getString("JointTableModelM")
        },
        {
          SixDOFArmResources.getString("JointTableModelTorque"),
          0.0d,
          0.0d,
          "<html>Nm / kg&middot;cm</html>"
        }
      },
      new String[] {
        SixDOFArmResources.getString("JointTableModelQuantity"),
        SixDOFArmResources.getString("JointTableModelValue"),
        SixDOFArmResources.getString("JointTableModelValue"),
        SixDOFArmResources.getString("JointTableModelUnits")
      }
    );
  }

  /**
   * Converts servo torque from {@code kg·cm} to {@code N·m}.
   */
  public static double kgCmToNm(double torqueKgCm, double gravity) {
    return torqueKgCm * gravity / 100.0d;
  }

  /**
   * Computes required static torque in {@code N·m} for a mass at a given lever arm.
   */
  public static double requiredTorqueNm(double massKg, double lengthMeters, double gravity) {
    if (massKg <= 0.0d || lengthMeters <= 0.0d || gravity <= 0.0d) {
      return 0.0d;
    }
    return massKg * gravity * lengthMeters;
  }

  /**
   * Computes maximum liftable mass in {@code kg} for a servo rated in {@code kg·cm}
   * at a given lever arm in meters.
   */
  public static double maxLiftableMassKg(double torqueKgCm, double lengthMeters, double gravity) {
    if (torqueKgCm <= 0.0d || lengthMeters <= 0.0d || gravity <= 0.0d) {
      return 0.0d;
    }
    double torqueNm = kgCmToNm(torqueKgCm, gravity);
    return torqueNm / (gravity * lengthMeters);
  }

  public void setOnRecalculate(Runnable callback) {
    this.onRecalculate = callback;
  }

  @Override
  public boolean isCellEditable(int row, int column) {
    return ((column == 1 && (row >= 0 && row <= 1)) || (column == 2 && row == 2));
  }

  public void setGravity(double gravity) {
    this.gravity = Math.max(0.0d, gravity);
    calculate();
  }

  public double getGravity() {
    return gravity;
  }

  public double getMass() {
    return getDoubleValue(getValueAt(0, 1));
  }

  public void setMass(double mass) {
    setValueAt(mass, 0, 1);
  }

  public double getMaxLiftableMass() {
    return getDoubleValue(getValueAt(0, 2));
  }

  public double getLength() {
    return getDoubleValue(getValueAt(1, 1));
  }

  public void setLength(double length) {
    setValueAt(length, 1, 1);
  }

  public double getTorque() {
    return getDoubleValue(getValueAt(2, 2));
  }

  public double getRequiredTorqueNm() {
    return getDoubleValue(getValueAt(2, 1));
  }

  public void setTorque(double torqueKgCm) {
    setValueAt(torqueKgCm, 2, 2);
  }

  public void calculate() {
    if (recalculating) {
      return;
    }
    recalculating = true;
    try {
      double mass = getDoubleValue(getValueAt(0, 1));
      double length = getDoubleValue(getValueAt(1, 1));
      double torqueKgCm = getDoubleValue(getValueAt(2, 2));

      super.setValueAt(round2(length), 1, 2);
      super.setValueAt(round2(requiredTorqueNm(mass, length, gravity)), 2, 1);
      super.setValueAt(round2(maxLiftableMassKg(torqueKgCm, length, gravity)), 0, 2);
    } finally {
      recalculating = false;
    }
    if (onRecalculate != null) {
      onRecalculate.run();
    }
  }

  private static double round2(double value) {
    if (!Double.isFinite(value)) {
      return 0.0d;
    }
    return Math.round(value * 100.0d) / 100.0d;
  }

  private static double getDoubleValue(Object val) {
    if (val instanceof Number) {
      return ((Number) val).doubleValue();
    }
    return 0.0d;
  }

  @Override
  public Class<?> getColumnClass(int columnIndex) {
    return getValueAt(0, columnIndex).getClass();
  }

  @Override
  public void setValueAt(Object aValue, int row, int column) {
    if (aValue instanceof Double) {
      aValue = round2((Double) aValue);
    }
    super.setValueAt(aValue, row, column);
    if (!recalculating && isCellEditable(row, column)) {
      calculate();
    }
  }
}
