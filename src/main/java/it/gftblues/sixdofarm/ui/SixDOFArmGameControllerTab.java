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

import it.gftblues.sixdofarm.SixDOFArmControllerInterface;
import java.awt.Desktop;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.net.URI;
import java.util.Set;
import javax.swing.AbstractListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

/**
 * Game controller tab of the {@code SixDOFArmControllerGUI}, supporting both
 * native JInput controllers, the ChromeOS/browser HTML5 Gamepad API bridge,
 * and per-axis control inversion.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class SixDOFArmGameControllerTab extends javax.swing.JPanel {

  private final SixDOFArmControllerInterface armController;

  private AbstractListModel<String> gameControllers;
  private boolean enableGamePads;

  public SixDOFArmGameControllerTab(SixDOFArmControllerInterface ac) {
    armController = ac;
    preInitializing();
    initComponents();
    postInitializing();
  }

  private void preInitializing() {
    enableGamePads = armController.areGameControllersEnabled();
    setGameControllerTab();
  }

  private void postInitializing() {
    setGameControllerTab();
    controllers.setEnabled(false);
    updateBridgeControls();
    syncInvertCheckBoxes();
  }

  public void refreshControllers() {
    enableGamePads = armController.areGameControllersEnabled();
    setGameControllerTab();
    updateBridgeControls();
    syncInvertCheckBoxes();
  }

  private void setGameControllerTab() {
    gameControllers = getGameControllersList();
    if (controllers != null) {
      controllers.setModel(gameControllers);
      controllers.setEnabled(false);
    }
    if (enableControllersCheckBox != null) {
      enableControllersCheckBox.setSelected(enableGamePads);
    }
  }

  private void updateBridgeControls() {
    if (bridgeUrlField == null || stopBridgeBtn == null) {
      return;
    }
    boolean running = armController.isBrowserGamepadBridgeRunning();
    bridgeUrlField.setText(armController.getBrowserGamepadBridgeUrl());
    stopBridgeBtn.setEnabled(running);
  }

  private void syncInvertCheckBoxes() {
    if (invShCheckBox == null) {
      return;
    }
    invShCheckBox.setSelected(armController.isGamepadAxisInverted("SH"));
    invSvCheckBox.setSelected(armController.isGamepadAxisInverted("SV"));
    invEvCheckBox.setSelected(armController.isGamepadAxisInverted("EV"));
    invWrCheckBox.setSelected(armController.isGamepadAxisInverted("WR"));
    invWvCheckBox.setSelected(armController.isGamepadAxisInverted("WV"));
    invCsCheckBox.setSelected(armController.isGamepadAxisInverted("CS"));
  }

  private AbstractListModel<String> getGameControllersList() {
    Set<String> ctrls = armController.getGameControllerNames();
    if (ctrls != null && !ctrls.isEmpty()) {
      return new AbstractListModel<String>() {
        final String[] strings = ctrls.toArray(new String[0]);

        @Override
        public int getSize() {
          return strings.length;
        }

        @Override
        public String getElementAt(int i) {
          return strings[i];
        }
      };
    } else {
      return new AbstractListModel<String>() {
        final String[] strings = {};

        @Override
        public int getSize() {
          return strings.length;
        }

        @Override
        public String getElementAt(int i) {
          return strings[i];
        }
      };
    }
  }

  private void initComponents() {
    innerPanel = new JPanel();
    enableControllersCheckBox = new JCheckBox();
    checkForControllersBtn = new JButton();
    controllersLabel = new JLabel();
    controllersScroller = new JScrollPane();
    controllers = new JList<>();

    bridgeLabel = new JLabel();
    bridgeUrlField = new JTextField();
    openBridgeBtn = new JButton();
    stopBridgeBtn = new JButton();

    invertLabel = new JLabel();
    invertPanel = new JPanel(new GridLayout(3, 2, 10, 4));
    invShCheckBox = new JCheckBox();
    invSvCheckBox = new JCheckBox();
    invEvCheckBox = new JCheckBox();
    invWrCheckBox = new JCheckBox();
    invWvCheckBox = new JCheckBox();
    invCsCheckBox = new JCheckBox();

    java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("it/gftblues/sixdofarm/SixDOFArm");
    enableControllersCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_ENABLE"));
    enableControllersCheckBox.addActionListener(this::enableControllersCheckBoxActionPerformed);

    checkForControllersBtn.setText(bundle.getString("TAB_GAME_CONTROLLERS_CHECK"));
    checkForControllersBtn.addActionListener(this::checkForControllersBtnActionPerformed);

    controllersLabel.setText(bundle.getString("TAB_GAME_CONTROLLERS_AVAILABLE"));

    controllers.setModel(gameControllers);
    controllersScroller.setViewportView(controllers);

    bridgeLabel.setText(bundle.getString("TAB_GAME_CONTROLLERS_BRIDGE"));
    bridgeUrlField.setEditable(false);
    bridgeUrlField.setText(armController.getBrowserGamepadBridgeUrl());

    openBridgeBtn.setText(bundle.getString("TAB_GAME_CONTROLLERS_OPEN_BRIDGE"));
    openBridgeBtn.addActionListener(evt -> openBrowserGamepadBridge());

    stopBridgeBtn.setText(bundle.getString("TAB_GAME_CONTROLLERS_STOP_BRIDGE"));
    stopBridgeBtn.setEnabled(false);
    stopBridgeBtn.addActionListener(evt -> {
      armController.stopBrowserGamepadBridge();
      refreshControllers();
    });

    invertLabel.setText(bundle.getString("TAB_GAME_CONTROLLERS_INVERT_TITLE"));
    invShCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_SH"));
    invSvCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_SV"));
    invEvCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_EV"));
    invWrCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_WR"));
    invWvCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_WV"));
    invCsCheckBox.setText(bundle.getString("TAB_GAME_CONTROLLERS_INV_CS"));

    invShCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("SH", invShCheckBox.isSelected()));
    invSvCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("SV", invSvCheckBox.isSelected()));
    invEvCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("EV", invEvCheckBox.isSelected()));
    invWrCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("WR", invWrCheckBox.isSelected()));
    invWvCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("WV", invWvCheckBox.isSelected()));
    invCsCheckBox.addActionListener(e -> armController.setGamepadInvertAxis("CS", invCsCheckBox.isSelected()));

    invertPanel.add(invShCheckBox);
    invertPanel.add(invSvCheckBox);
    invertPanel.add(invEvCheckBox);
    invertPanel.add(invWrCheckBox);
    invertPanel.add(invWvCheckBox);
    invertPanel.add(invCsCheckBox);

    javax.swing.GroupLayout innerPanelLayout = new javax.swing.GroupLayout(innerPanel);
    innerPanel.setLayout(innerPanelLayout);
    innerPanelLayout.setHorizontalGroup(
      innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(innerPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addGroup(innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
          .addGroup(innerPanelLayout.createSequentialGroup()
            .addGroup(innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
              .addComponent(controllersLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
              .addComponent(controllersScroller, javax.swing.GroupLayout.DEFAULT_SIZE, 280, Short.MAX_VALUE))
            .addGap(12, 12, 12)
            .addComponent(checkForControllersBtn))
          .addGroup(innerPanelLayout.createSequentialGroup()
            .addComponent(enableControllersCheckBox)
            .addGap(0, 0, Short.MAX_VALUE))
          .addComponent(bridgeLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
          .addGroup(innerPanelLayout.createSequentialGroup()
            .addComponent(bridgeUrlField, javax.swing.GroupLayout.DEFAULT_SIZE, 220, Short.MAX_VALUE)
            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
            .addComponent(openBridgeBtn)
            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
            .addComponent(stopBridgeBtn))
          .addComponent(invertLabel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
          .addComponent(invertPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
        .addContainerGap())
    );
    innerPanelLayout.setVerticalGroup(
      innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(innerPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addGroup(innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
          .addComponent(controllersLabel)
          .addComponent(checkForControllersBtn))
        .addGap(4, 4, 4)
        .addComponent(controllersScroller, javax.swing.GroupLayout.PREFERRED_SIZE, 110, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addGap(12, 12, 12)
        .addComponent(enableControllersCheckBox)
        .addGap(14, 14, 14)
        .addComponent(bridgeLabel)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addGroup(innerPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
          .addComponent(bridgeUrlField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
          .addComponent(openBridgeBtn)
          .addComponent(stopBridgeBtn))
        .addGap(16, 16, 16)
        .addComponent(invertLabel)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addComponent(invertPanel, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addContainerGap())
    );

    javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
    this.setLayout(layout);
    layout.setHorizontalGroup(
      layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(layout.createSequentialGroup()
        .addContainerGap()
        .addComponent(innerPanel, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
        .addContainerGap())
    );
    layout.setVerticalGroup(
      layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(layout.createSequentialGroup()
        .addContainerGap()
        .addComponent(innerPanel, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
    );
  }

  private void openBrowserGamepadBridge() {
    if (!armController.startBrowserGamepadBridge()) {
      return;
    }
    refreshControllers();
    String url = armController.getBrowserGamepadBridgeUrl();
    try {
      Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(url), null);
    } catch (Throwable ignored) {
      // Clipboard may be unavailable in headless environments
    }
    boolean launched = false;
    try {
      if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(new URI(url));
        launched = true;
      }
    } catch (Exception ignored) {
      launched = false;
    }
    if (!launched) {
      try {
        new ProcessBuilder("xdg-open", url).start();
      } catch (IOException ignored) {
        // User can paste URL manually
      }
    }
  }

  private void enableControllersCheckBoxActionPerformed(java.awt.event.ActionEvent evt) {
    enableGamePads = this.enableControllersCheckBox.isSelected();
    armController.enableGameControllers(enableGamePads);
  }

  private void checkForControllersBtnActionPerformed(java.awt.event.ActionEvent evt) {
    armController.searchForGameControllers();
    setGameControllerTab();
  }

  private JButton checkForControllersBtn;
  private JList<String> controllers;
  private JLabel controllersLabel;
  private JScrollPane controllersScroller;
  private JCheckBox enableControllersCheckBox;
  private JLabel bridgeLabel;
  private JTextField bridgeUrlField;
  private JButton openBridgeBtn;
  private JButton stopBridgeBtn;
  private JLabel invertLabel;
  private JPanel invertPanel;
  private JCheckBox invShCheckBox;
  private JCheckBox invSvCheckBox;
  private JCheckBox invEvCheckBox;
  private JCheckBox invWrCheckBox;
  private JCheckBox invWvCheckBox;
  private JCheckBox invCsCheckBox;
  private JPanel innerPanel;

  public boolean isGameControllerEnabled() {
    return enableControllersCheckBox.isSelected();
  }

  public void setGameCOntrollerEnabled(boolean enable) {
    enableGamePads = enable;
    enableControllersCheckBox.setSelected(enable);
  }
}
