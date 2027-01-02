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

import it.gftblues.sixdofarm.ArmPose;
import it.gftblues.sixdofarm.InverseKinematics;
import it.gftblues.sixdofarm.SixDOFArmControllerInterface;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JTextField;

/**
 * Interactive 2D Simulator, Cartesian Inverse Kinematics (X, Y, Z, Pitch),
 * Speed control, Quick Poses (Home / Park / Relax), and Teach-and-Repeat
 * (Record Pose) tab.
 *
 * @since 1.1
 */
public class SixDOFArmCartesianTab extends JPanel {

  private final SixDOFArmControllerGUI gui;
  private final SixDOFArmControllerInterface armController;

  private final ArmPreviewPanel previewPanel;
  private final JTextField xField = new JTextField("0.000", 6);
  private final JTextField yField = new JTextField("0.200", 6);
  private final JTextField zField = new JTextField("0.250", 6);
  private final JTextField pitchField = new JTextField("90", 5);
  private final JSlider speedSlider = new JSlider(1, 100, 75);
  private final JLabel speedValueLabel = new JLabel("75%");
  private final JLabel statusLabel = new JLabel(" ");

  public SixDOFArmCartesianTab(
          SixDOFArmControllerGUI gui,
          SixDOFArmControllerInterface armController
  ) {
    this.gui = gui;
    this.armController = armController;
    this.previewPanel = new ArmPreviewPanel(armController.getCollisionDetector());

    setLayout(new BorderLayout(6, 6));
    setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
    setPreferredSize(new java.awt.Dimension(535, 462));

    add(previewPanel, BorderLayout.CENTER);
    add(buildControlArea(), BorderLayout.SOUTH);

    refreshFromPose(armController.getCurrentPose());
  }

  private JPanel buildControlArea() {
    JPanel container = new JPanel(new GridBagLayout());
    GridBagConstraints c = new GridBagConstraints();
    c.insets = new Insets(3, 4, 3, 4);
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1.0;

    // Row 0: Cartesian IK controls
    JPanel ikPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
    ikPanel.setBorder(BorderFactory.createTitledBorder("Cartesian Target (IK)"));
    ikPanel.add(new JLabel("X(m):"));
    ikPanel.add(xField);
    ikPanel.add(new JLabel("Y(m):"));
    ikPanel.add(yField);
    ikPanel.add(new JLabel("Z(m):"));
    ikPanel.add(zField);
    ikPanel.add(new JLabel("Pitch(°):"));
    ikPanel.add(pitchField);
    JButton moveIkBtn = new JButton("Move IK");
    moveIkBtn.addActionListener(e -> executeCartesianMove());
    ikPanel.add(moveIkBtn);

    c.gridx = 0;
    c.gridy = 0;
    container.add(ikPanel, c);

    // Row 1: Speed slider
    JPanel speedPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    speedPanel.add(new JLabel("Speed:"));
    speedSlider.setPreferredSize(new java.awt.Dimension(220, 24));
    speedSlider.addChangeListener(e -> {
      int val = speedSlider.getValue();
      speedValueLabel.setText(val + "%");
      if (!speedSlider.getValueIsAdjusting()) {
        armController.setSpeed(val);
      }
    });
    speedPanel.add(speedSlider);
    speedPanel.add(speedValueLabel);

    c.gridy = 1;
    container.add(speedPanel, c);

    // Row 2: Quick poses + Teach & Repeat
    JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    JButton homeBtn = new JButton("Home");
    homeBtn.addActionListener(e -> {
      armController.moveToPose(ArmPose.HOME);
      refreshFromPose(armController.getCurrentPose());
    });
    JButton parkBtn = new JButton("Park");
    parkBtn.addActionListener(e -> {
      armController.moveToPose(ArmPose.PARK);
      refreshFromPose(armController.getCurrentPose());
    });
    JButton relaxBtn = new JButton("Relax (PWM Off)");
    relaxBtn.addActionListener(e -> {
      armController.relaxServos();
      statusLabel.setText("Servos relaxed (PWM off).");
    });
    JButton recordBtn = new JButton("Record Pose → Program");
    recordBtn.addActionListener(e -> {
      String cmd = gui.recordCurrentPoseToProgram();
      statusLabel.setText("Recorded: " + cmd);
    });

    actionsPanel.add(homeBtn);
    actionsPanel.add(parkBtn);
    actionsPanel.add(relaxBtn);
    actionsPanel.add(recordBtn);

    c.gridy = 2;
    container.add(actionsPanel, c);

    // Row 3: Status
    c.gridy = 3;
    container.add(statusLabel, c);

    return container;
  }

  private void executeCartesianMove() {
    try {
      double x = Double.parseDouble(xField.getText().trim());
      double y = Double.parseDouble(yField.getText().trim());
      double z = Double.parseDouble(zField.getText().trim());
      double pitch = Double.parseDouble(pitchField.getText().trim());

      boolean ok = armController.moveToCartesian(x, y, z, pitch);
      if (ok) {
        ArmPose current = armController.getCurrentPose();
        refreshFromPose(current);
        statusLabel.setText("Moved to " + current);
      } else {
        statusLabel.setText("Target unreachable or unsafe (collision / joint limits).");
      }
    } catch (NumberFormatException ex) {
      statusLabel.setText("Enter valid numeric coordinates (meters) and pitch (degrees).");
    }
  }

  public void refreshFromPose(ArmPose pose) {
    if (pose == null) {
      return;
    }
    previewPanel.updatePose(pose, armController.getCollisionDetector());
    double[] xyz = InverseKinematics.forwardKinematics(pose, armController.getCollisionDetector());
    xField.setText(String.format(Locale.US, "%.3f", xyz[0]));
    yField.setText(String.format(Locale.US, "%.3f", xyz[1]));
    zField.setText(String.format(Locale.US, "%.3f", xyz[2]));
    int pitch = pose.getShoulderVertical() + pose.getElbowVertical() + pose.getWristVertical();
    pitchField.setText(Integer.toString(pitch));
  }
}
