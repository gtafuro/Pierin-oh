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

import it.gftblues.sixdofarm.PierinhoLanguage;
import it.gftblues.sixdofarm.SixDOFArmControllerInterface;
import it.gftblues.sixdofarm.ai.GeminiCliAssistant;
import it.gftblues.sixdofarm.vision.WorkspaceCalibrator;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/**
 * Natural-language AI Assistant tab powered by the local {@code gemini} CLI
 * and deterministic Pierin-oh! Script 2.0 verification + 4-point table
 * homography calibration.
 *
 * @since 2.0
 */
public class SixDOFArmAssistantTab extends JPanel {

  private final SixDOFArmControllerGUI gui;
  private final SixDOFArmControllerInterface armController;

  private JComboBox<String> modelCombo;
  private JCheckBox includeCameraCheck;
  private JLabel calStatusLabel;
  private JButton calibrateBtn;
  private JButton clearCalBtn;

  private JTextArea promptArea;
  private JButton generateBtn;
  private JButton cancelBtn;

  private JTextArea scriptPreviewArea;
  private JLabel statusLabel;
  private JButton verifyBtn;
  private JButton runBtn;
  private JButton sendToProgramBtn;

  private SwingWorker<GeminiCliAssistant.AssistantResult, Void> activeWorker;

  public SixDOFArmAssistantTab(SixDOFArmControllerGUI gui, SixDOFArmControllerInterface armController) {
    this.gui = gui;
    this.armController = armController;
    initComponents();
    refreshConfigState();
  }

  private void initComponents() {
    setLayout(new BorderLayout(8, 8));
    setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

    // Top configuration & calibration bar
    JPanel topPanel = new JPanel();
    topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));

    JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    row1.add(new JLabel("Gemini model:"));
    modelCombo = new JComboBox<>(new String[]{
      "default",
      "gemini-2.5-flash",
      "gemini-2.5-pro"
    });
    modelCombo.setEditable(true);
    modelCombo.setPreferredSize(new Dimension(170, 26));
    modelCombo.addActionListener(e -> {
      Object sel = modelCombo.getSelectedItem();
      String m = sel != null ? sel.toString().trim() : "";
      armController.setGeminiModel("default".equalsIgnoreCase(m) ? "" : m);
    });
    row1.add(modelCombo);

    includeCameraCheck = new JCheckBox("Include camera snapshot", true);
    row1.add(includeCameraCheck);

    JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    calibrateBtn = new JButton("Calibrate Table (4 pts)...");
    calibrateBtn.addActionListener(e -> openCalibrationDialog());
    row2.add(calibrateBtn);

    clearCalBtn = new JButton("Clear Cal");
    clearCalBtn.addActionListener(e -> {
      armController.setWorkspaceCalibrator(null);
      updateCalibrationBadge();
    });
    row2.add(clearCalBtn);

    calStatusLabel = new JLabel();
    row2.add(calStatusLabel);

    topPanel.add(row1);
    topPanel.add(row2);
    add(topPanel, BorderLayout.NORTH);

    // Center split: natural-language prompt on top, generated .piho script below
    JPanel promptPanel = new JPanel(new BorderLayout(4, 4));
    promptPanel.setBorder(BorderFactory.createTitledBorder(
            "Instruction (natural language — Italian or English)"));
    promptArea = new JTextArea(4, 40);
    promptArea.setLineWrap(true);
    promptArea.setWrapStyleWord(true);
    promptArea.setText("Saluta aprendo e chiudendo la pinza 2 volte, poi torna in park.");
    promptPanel.add(new JScrollPane(promptArea), BorderLayout.CENTER);

    JPanel promptBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
    generateBtn = new JButton("Generate & Verify (.piho)");
    generateBtn.setFont(generateBtn.getFont().deriveFont(Font.BOLD));
    generateBtn.addActionListener(e -> startGeneration());
    cancelBtn = new JButton("Cancel");
    cancelBtn.setEnabled(false);
    cancelBtn.addActionListener(e -> cancelGeneration());
    promptBtns.add(cancelBtn);
    promptBtns.add(generateBtn);
    promptPanel.add(promptBtns, BorderLayout.SOUTH);

    JPanel scriptPanel = new JPanel(new BorderLayout(4, 4));
    scriptPanel.setBorder(BorderFactory.createTitledBorder(
            "Generated Pierin-oh! Script 2.0 (editable & deterministically verified)"));
    scriptPreviewArea = new JTextArea(12, 40);
    scriptPreviewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    scriptPanel.add(new JScrollPane(scriptPreviewArea), BorderLayout.CENTER);

    JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, promptPanel, scriptPanel);
    split.setResizeWeight(0.32);
    split.setDividerSize(6);
    add(split, BorderLayout.CENTER);

    // Bottom status + safe execution buttons
    JPanel bottomPanel = new JPanel(new BorderLayout(8, 4));
    statusLabel = new JLabel("Ready. Gemini CLI: "
            + GeminiCliAssistant.resolveExecutable(armController.getGeminiCliPath()));
    bottomPanel.add(statusLabel, BorderLayout.NORTH);

    JPanel actionBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
    verifyBtn = new JButton("Verify");
    verifyBtn.addActionListener(e -> verifyCurrentPreview());

    sendToProgramBtn = new JButton("Send to Program Tab");
    sendToProgramBtn.setEnabled(false);
    sendToProgramBtn.addActionListener(e -> {
      String code = scriptPreviewArea.getText().trim();
      if (!code.isEmpty() && gui != null) {
        gui.loadGeneratedProgram(code);
      }
    });

    runBtn = new JButton("Run Now");
    runBtn.setBackground(new Color(35, 134, 54));
    runBtn.setForeground(Color.WHITE);
    runBtn.setOpaque(true);
    runBtn.setEnabled(false);
    runBtn.addActionListener(e -> runVerifiedPreview());

    actionBtns.add(verifyBtn);
    actionBtns.add(sendToProgramBtn);
    actionBtns.add(runBtn);
    bottomPanel.add(actionBtns, BorderLayout.SOUTH);

    add(bottomPanel, BorderLayout.SOUTH);
  }

  public void refreshConfigState() {
    String savedModel = armController.getGeminiModel();
    modelCombo.setSelectedItem(savedModel == null || savedModel.isBlank() ? "default" : savedModel);
    updateCalibrationBadge();
  }

  private void updateCalibrationBadge() {
    boolean calibrated = armController.getWorkspaceCalibrator() != null;
    if (calibrated) {
      calStatusLabel.setText("Table calibrated (4-pt homography active)");
      calStatusLabel.setForeground(new Color(26, 127, 55));
      clearCalBtn.setEnabled(true);
    } else {
      calStatusLabel.setText("Not calibrated (optional for visual pick & place)");
      calStatusLabel.setForeground(Color.DARK_GRAY);
      clearCalBtn.setEnabled(false);
    }
  }

  private void startGeneration() {
    String instruction = promptArea.getText().trim();
    if (instruction.isEmpty()) {
      setStatus("Please write an instruction first.", Color.RED.darker());
      return;
    }
    boolean wantSnapshot = includeCameraCheck.isSelected();
    if (wantSnapshot && armController.getLatestCameraFrame() == null) {
      setStatus("Generating via Gemini CLI (no live camera frame yet — text only)...", new Color(160, 100, 0));
    } else {
      setStatus("Calling local Gemini CLI" + (wantSnapshot ? " with camera snapshot" : "") + "...", new Color(0, 90, 170));
    }

    generateBtn.setEnabled(false);
    cancelBtn.setEnabled(true);
    runBtn.setEnabled(false);
    sendToProgramBtn.setEnabled(false);

    activeWorker = new SwingWorker<GeminiCliAssistant.AssistantResult, Void>() {
      @Override
      protected GeminiCliAssistant.AssistantResult doInBackground() {
        return armController.generateProgramFromPrompt(instruction, wantSnapshot);
      }

      @Override
      protected void done() {
        generateBtn.setEnabled(true);
        cancelBtn.setEnabled(false);
        if (isCancelled()) {
          setStatus("Generation cancelled.", Color.DARK_GRAY);
          return;
        }
        try {
          GeminiCliAssistant.AssistantResult result = get();
          if (!result.isCliSucceeded()) {
            setStatus(result.getErrorMessage(), Color.RED.darker());
            return;
          }
          scriptPreviewArea.setText(result.getScript());
          scriptPreviewArea.setCaretPosition(0);
          sendToProgramBtn.setEnabled(!result.getScript().isBlank());
          if (result.isReadyToRun()) {
            String suffix = result.wasRetried() ? " (auto-corrected on retry)" : "";
            setStatus("Verified OK — collision-free and ready to run" + suffix + ".", new Color(26, 127, 55));
            runBtn.setEnabled(true);
          } else {
            setStatus("Verification failed: " + result.getErrorMessage(), Color.RED.darker());
            runBtn.setEnabled(false);
          }
        } catch (Exception ex) {
          setStatus("Error: " + ex.getMessage(), Color.RED.darker());
        }
      }
    };
    activeWorker.execute();
  }

  private void cancelGeneration() {
    if (activeWorker != null && !activeWorker.isDone()) {
      activeWorker.cancel(true);
    }
  }

  private void verifyCurrentPreview() {
    String code = scriptPreviewArea.getText().trim();
    if (code.isEmpty()) {
      setStatus("Nothing to verify.", Color.DARK_GRAY);
      runBtn.setEnabled(false);
      return;
    }
    WorkspaceCalibrator cal = armController.getWorkspaceCalibrator();
    if (cal != null) {
      String resolved = cal.resolvePixelCalls(code);
      if (!resolved.equals(code)) {
        code = resolved;
        scriptPreviewArea.setText(code);
      }
    }
    PierinhoLanguage.VerificationResult res = armController.verifyProgram(code);
    sendToProgramBtn.setEnabled(true);
    if (res.isValid()) {
      setStatus("Verified OK — collision-free and ready to run.", new Color(26, 127, 55));
      runBtn.setEnabled(true);
    } else {
      setStatus("Verification failed: " + String.join("; ", res.getErrors()), Color.RED.darker());
      runBtn.setEnabled(false);
    }
  }

  private void runVerifiedPreview() {
    String code = scriptPreviewArea.getText().trim();
    if (code.isEmpty()) {
      return;
    }
    PierinhoLanguage.VerificationResult res = armController.verifyProgram(code);
    if (!res.isValid()) {
      setStatus("Blocked: " + String.join("; ", res.getErrors()), Color.RED.darker());
      runBtn.setEnabled(false);
      return;
    }
    if (!armController.isArmConnected() && !armController.isSimulationMode()) {
      setStatus("Connect to Arduino (or enable Simulation Mode) before running.", Color.RED.darker());
      return;
    }
    setStatus("Executing verified script...", new Color(0, 90, 170));
    armController.runProgram(code);
  }

  private void setStatus(String message, Color color) {
    statusLabel.setText(message);
    statusLabel.setToolTipText(message);
    statusLabel.setForeground(color);
    if (Color.RED.darker().equals(color) && message != null && !message.isBlank()) {
      gui.sendFeedback("[AI] " + message + "\n");
    }
  }

  private void openCalibrationDialog() {
    BufferedImage snapshot = armController.getLatestCameraFrame();
    if (snapshot == null) {
      JOptionPane.showMessageDialog(
              this,
              "No live camera frame available yet.\nStart the camera in the Face Recognition tab first, then click Calibrate Table.",
              "Camera Snapshot Required",
              JOptionPane.INFORMATION_MESSAGE
      );
      return;
    }

    JDialog dlg = new JDialog(gui, "4-Point Table Calibration (TL, TR, BR, BL)", true);
    dlg.setLayout(new BorderLayout(8, 8));

    double[][] worldDefaults = WorkspaceCalibrator.DEFAULT_WORLD_CORNERS;
    WorkspaceCalibrator existing = armController.getWorkspaceCalibrator();
    if (existing != null) {
      worldDefaults = existing.getWorldCorners();
    }

    final double[][] pickedPixels = new double[4][2];
    final int[] pickedCount = {0};
    final String[] labels = {"1. Top-Left", "2. Top-Right", "3. Bottom-Right", "4. Bottom-Left"};

    JLabel guideLabel = new JLabel("Click corner " + labels[0] + " on the image below.");
    guideLabel.setBorder(BorderFactory.createEmptyBorder(6, 8, 2, 8));
    dlg.add(guideLabel, BorderLayout.NORTH);

    JPanel imgPanel = new JPanel() {
      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.drawImage(snapshot, 0, 0, getWidth(), getHeight(), null);
        double sx = (double) getWidth() / snapshot.getWidth();
        double sy = (double) getHeight() / snapshot.getHeight();
        g2.setColor(Color.GREEN);
        for (int i = 0; i < pickedCount[0]; i++) {
          int px = (int) Math.round(pickedPixels[i][0] * sx);
          int py = (int) Math.round(pickedPixels[i][1] * sy);
          g2.fillOval(px - 5, py - 5, 10, 10);
          g2.drawString(String.valueOf(i + 1), px + 8, py - 4);
        }
      }
    };
    imgPanel.setPreferredSize(new Dimension(Math.min(640, snapshot.getWidth()), Math.min(480, snapshot.getHeight())));
    imgPanel.addMouseListener(new MouseAdapter() {
      @Override
      public void mouseClicked(MouseEvent e) {
        if (pickedCount[0] >= 4) {
          return;
        }
        double u = e.getX() * (double) snapshot.getWidth() / imgPanel.getWidth();
        double v = e.getY() * (double) snapshot.getHeight() / imgPanel.getHeight();
        pickedPixels[pickedCount[0]][0] = u;
        pickedPixels[pickedCount[0]][1] = v;
        pickedCount[0]++;
        if (pickedCount[0] < 4) {
          guideLabel.setText("Click corner " + labels[pickedCount[0]] + " on the image below.");
        } else {
          guideLabel.setText("All 4 corners selected! Verify world coordinates (meters) and click Save.");
        }
        imgPanel.repaint();
      }
    });
    dlg.add(imgPanel, BorderLayout.CENTER);

    JPanel bottom = new JPanel(new BorderLayout(6, 6));
    bottom.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));

    JPanel coordsGrid = new JPanel(new GridLayout(4, 3, 6, 4));
    JTextField[][] worldFields = new JTextField[4][2];
    for (int i = 0; i < 4; i++) {
      coordsGrid.add(new JLabel(labels[i] + " (x, y m):"));
      worldFields[i][0] = new JTextField(String.format(Locale.US, "%.3f", worldDefaults[i][0]));
      worldFields[i][1] = new JTextField(String.format(Locale.US, "%.3f", worldDefaults[i][1]));
      coordsGrid.add(worldFields[i][0]);
      coordsGrid.add(worldFields[i][1]);
    }
    bottom.add(coordsGrid, BorderLayout.CENTER);

    JPanel dlgBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    JButton resetPtsBtn = new JButton("Reset Clicks");
    resetPtsBtn.addActionListener(e -> {
      pickedCount[0] = 0;
      guideLabel.setText("Click corner " + labels[0] + " on the image below.");
      imgPanel.repaint();
    });
    JButton saveBtn = new JButton("Save Calibration");
    saveBtn.addActionListener(e -> {
      if (pickedCount[0] < 4) {
        JOptionPane.showMessageDialog(dlg, "Please click all 4 corners on the image first.");
        return;
      }
      double[][] world = new double[4][2];
      try {
        for (int i = 0; i < 4; i++) {
          world[i][0] = Double.parseDouble(worldFields[i][0].getText().trim());
          world[i][1] = Double.parseDouble(worldFields[i][1].getText().trim());
        }
      } catch (NumberFormatException ex) {
        JOptionPane.showMessageDialog(dlg, "Invalid number in world coordinates.");
        return;
      }
      WorkspaceCalibrator cal = WorkspaceCalibrator.fromFourPoints(pickedPixels, world);
      if (cal == null) {
        JOptionPane.showMessageDialog(dlg, "Selected points are collinear or degenerate. Try clicking 4 distinct corners.");
        return;
      }
      armController.setWorkspaceCalibrator(cal);
      updateCalibrationBadge();
      dlg.dispose();
    });
    JButton closeBtn = new JButton("Cancel");
    closeBtn.addActionListener(e -> dlg.dispose());

    dlgBtns.add(resetPtsBtn);
    dlgBtns.add(Box.createHorizontalStrut(8));
    dlgBtns.add(closeBtn);
    dlgBtns.add(saveBtn);
    bottom.add(dlgBtns, BorderLayout.SOUTH);

    dlg.add(bottom, BorderLayout.SOUTH);
    dlg.pack();
    dlg.setLocationRelativeTo(gui);
    dlg.setVisible(true);
  }
}
