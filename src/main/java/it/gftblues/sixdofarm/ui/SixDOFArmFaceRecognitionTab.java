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
import it.gftblues.sixdofarm.controllers.FaceRecognitionDevice;
import it.gftblues.utils.FileUtils;
import it.gftblues.utils.ValidFilename;
import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Face recognition tab of the {@code SixDOFArmControllerGUI}, supporting local
 * USB cameras, the ChromeOS/browser camera bridge, and MJPEG/RTSP stream URLs.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class SixDOFArmFaceRecognitionTab extends javax.swing.JPanel {
  private static final String NO_VIDEO_BACKGROUND =
          "/it/gftblues/sixdofarm/video-off.png";
  private static final String STOP_ICON = "/it/gftblues/sixdofarm/stop.png";
  private static final String PLAY_ICON = "/it/gftblues/sixdofarm/play.png";

  private static final int VIDEO_WIDTH = 515;
  private static final int VIDEO_HEIGHT = 348;

  private static final int IDX_USB_0 = 0;
  private static final int IDX_USB_1 = 1;
  private static final int IDX_BROWSER_BRIDGE = 2;
  private static final int IDX_STREAM_URL = 3;

  private final SixDOFArmControllerGUI gui;
  private final SixDOFArmControllerInterface armController;

  private boolean useFaceRecognition = false;
  private boolean updatingSourceUi = false;
  private String cachedStreamUrl = "";
  private String cachedBridgeUrl = "http://localhost:8765";
  private BufferedImage noVideoImage = null;

  public SixDOFArmFaceRecognitionTab(
          SixDOFArmControllerGUI gui,
          SixDOFArmControllerInterface ac
  ) {
    this.gui = gui;
    armController = ac;
    preInitializing();
    initComponents();
    postInitializing();
  }

  private void preInitializing() {
    URL res = SixDOFArmControllerGUI.class.getResource(NO_VIDEO_BACKGROUND);
    if (res != null) {
      try {
        noVideoImage = ImageIO.read(res);
      } catch (IOException ex) {
        Logger.getLogger(SixDOFArmFaceRecognitionTab.class.getName()).log(Level.WARNING, null, ex);
      }
    }
  }

  private void postInitializing() {
    setPlayStopBtn();
    if (!useFaceRecognition) {
      videoHasStopped();
    }
    updateSourceDetailUi();
    this.classifierFilename.getDocument().addDocumentListener(
            new DocumentListener() {
      @Override
      public void insertUpdate(DocumentEvent e) {
        enablePlayStopBtn();
      }

      @Override
      public void removeUpdate(DocumentEvent e) {
        enablePlayStopBtn();
      }

      @Override
      public void changedUpdate(DocumentEvent e) {
        enablePlayStopBtn();
      }
    });
  }

  private void enablePlayStopBtn() {
    if (!useFaceRecognition) {
      playStopBtn.setEnabled(((ValidFilename) classifierFilename).exists());
    }
  }

  private void initComponents() {
    innerTab = new JPanel();
    videoCanvas = new VideoCanvas();
    sourceControlPanel = new JPanel();
    sourceLabel = new JLabel();
    sourceCombo = new JComboBox<>(new String[]{
      "USB Camera (0)",
      "USB Camera (1)",
      "Browser Bridge (Chrome)",
      "Stream URL"
    });
    sourceDetailField = new JTextField();
    openBridgeBtn = new JButton();

    videoControlPanel = new JPanel();
    classifierFilenameLabel = new JLabel();
    classifierFilename = new ValidFilename();
    selectBtn = new JButton();
    playStopBtn = new JButton();

    innerTab.setMaximumSize(new java.awt.Dimension(535, 462));
    innerTab.setMinimumSize(new java.awt.Dimension(535, 462));
    innerTab.setLayout(new org.netbeans.lib.awtextra.AbsoluteLayout());

    videoCanvas.setMinimumSize(new java.awt.Dimension(160, 120));
    videoCanvas.setPreferredSize(new java.awt.Dimension(VIDEO_WIDTH, VIDEO_HEIGHT));
    innerTab.add(videoCanvas, new org.netbeans.lib.awtextra.AbsoluteConstraints(10, 10, VIDEO_WIDTH, VIDEO_HEIGHT));

    java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("it/gftblues/sixdofarm/SixDOFArm");
    sourceLabel.setText(bundle.getString("TAB_VIDEO_SOURCE"));
    openBridgeBtn.setText(bundle.getString("TAB_VIDEO_OPEN_BRIDGE_BTN"));
    openBridgeBtn.setToolTipText("Open browser camera bridge in Chrome");

    sourceCombo.addActionListener(evt -> {
      if (!updatingSourceUi) {
        updateSourceDetailUi();
        applySelectedVideoSource();
      }
    });
    sourceDetailField.addActionListener(evt -> {
      if (!updatingSourceUi && sourceCombo.getSelectedIndex() == IDX_STREAM_URL) {
        cachedStreamUrl = sourceDetailField.getText().trim();
        applySelectedVideoSource();
      }
    });
    openBridgeBtn.addActionListener(evt -> openBridgeInBrowser());

    javax.swing.GroupLayout sourceControlPanelLayout = new javax.swing.GroupLayout(sourceControlPanel);
    sourceControlPanel.setLayout(sourceControlPanelLayout);
    sourceControlPanelLayout.setHorizontalGroup(
      sourceControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(sourceControlPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addComponent(sourceLabel)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addComponent(sourceCombo, javax.swing.GroupLayout.PREFERRED_SIZE, 185, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addComponent(sourceDetailField, javax.swing.GroupLayout.DEFAULT_SIZE, 195, Short.MAX_VALUE)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addComponent(openBridgeBtn, javax.swing.GroupLayout.PREFERRED_SIZE, 75, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addContainerGap())
    );
    sourceControlPanelLayout.setVerticalGroup(
      sourceControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(sourceControlPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addGroup(sourceControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
          .addComponent(sourceLabel)
          .addComponent(sourceCombo, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
          .addComponent(sourceDetailField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
          .addComponent(openBridgeBtn))
        .addContainerGap())
    );
    innerTab.add(sourceControlPanel, new org.netbeans.lib.awtextra.AbsoluteConstraints(0, 366, 535, 40));

    classifierFilenameLabel.setText(bundle.getString("TAB_VIDEO_CLASSIFIER"));
    selectBtn.setText(bundle.getString("TAB_VIDEO_SELECT_BTN"));
    selectBtn.addActionListener(this::selectBtnActionPerformed);

    javax.swing.GroupLayout videoControlPanelLayout = new javax.swing.GroupLayout(videoControlPanel);
    videoControlPanel.setLayout(videoControlPanelLayout);
    videoControlPanelLayout.setHorizontalGroup(
      videoControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(videoControlPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addComponent(classifierFilenameLabel)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
        .addComponent(classifierFilename, javax.swing.GroupLayout.DEFAULT_SIZE, 297, Short.MAX_VALUE)
        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
        .addComponent(selectBtn, javax.swing.GroupLayout.PREFERRED_SIZE, 81, javax.swing.GroupLayout.PREFERRED_SIZE)
        .addContainerGap())
    );
    videoControlPanelLayout.setVerticalGroup(
      videoControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addGroup(videoControlPanelLayout.createSequentialGroup()
        .addContainerGap()
        .addGroup(videoControlPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
          .addComponent(classifierFilenameLabel)
          .addComponent(classifierFilename, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
          .addComponent(selectBtn))
        .addContainerGap())
    );

    innerTab.add(videoControlPanel, new org.netbeans.lib.awtextra.AbsoluteConstraints(0, 411, 480, 40));

    playStopBtn.setMaximumSize(new java.awt.Dimension(40, 40));
    playStopBtn.setMinimumSize(new java.awt.Dimension(40, 40));
    playStopBtn.setPreferredSize(new java.awt.Dimension(40, 40));
    playStopBtn.addActionListener(this::playStopBtnActionPerformed);
    innerTab.add(playStopBtn, new org.netbeans.lib.awtextra.AbsoluteConstraints(485, 411, -1, -1));

    javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
    this.setLayout(layout);
    layout.setHorizontalGroup(
      layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addComponent(innerTab, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
    );
    layout.setVerticalGroup(
      layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
      .addComponent(innerTab, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
    );
  }

  private void updateSourceDetailUi() {
    int sel = sourceCombo.getSelectedIndex();
    if (sel == IDX_BROWSER_BRIDGE) {
      String url = armController != null ? armController.getVideoBridgeUrl() : cachedBridgeUrl;
      cachedBridgeUrl = url;
      sourceDetailField.setText(url);
      sourceDetailField.setEditable(false);
      sourceDetailField.setToolTipText("Open this URL in Chrome after pressing Play");
      openBridgeBtn.setEnabled(true);
    } else if (sel == IDX_STREAM_URL) {
      sourceDetailField.setText(cachedStreamUrl);
      sourceDetailField.setEditable(true);
      sourceDetailField.setToolTipText("Enter an HTTP MJPEG or RTSP camera URL");
      openBridgeBtn.setEnabled(false);
    } else {
      int camIdx = (sel == IDX_USB_1) ? 1 : 0;
      sourceDetailField.setText("/dev/video" + camIdx);
      sourceDetailField.setEditable(false);
      sourceDetailField.setToolTipText("External or local USB UVC camera index " + camIdx);
      openBridgeBtn.setEnabled(false);
    }
  }

  private void applySelectedVideoSource() {
    if (armController == null) {
      return;
    }
    int sel = sourceCombo.getSelectedIndex();
    if (sel == IDX_BROWSER_BRIDGE) {
      armController.setVideoSource(FaceRecognitionDevice.VideoSourceMode.BROWSER_BRIDGE.name(), 0, cachedStreamUrl);
    } else if (sel == IDX_STREAM_URL) {
      cachedStreamUrl = sourceDetailField.getText().trim();
      armController.setVideoSource(FaceRecognitionDevice.VideoSourceMode.STREAM_URL.name(), 0, cachedStreamUrl);
    } else {
      int camIdx = (sel == IDX_USB_1) ? 1 : 0;
      armController.setVideoSource(FaceRecognitionDevice.VideoSourceMode.LOCAL_CAMERA.name(), camIdx, cachedStreamUrl);
    }
  }

  private void openBridgeInBrowser() {
    String url = armController != null ? armController.getVideoBridgeUrl() : cachedBridgeUrl;
    try {
      Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(url), null);
    } catch (Throwable ignored) {
      // Clipboard may be unavailable in headless environments
    }
    if (!useFaceRecognition && playStopBtn.isEnabled()) {
      useFaceRecognition = true;
      setPlayStopBtn();
      applySelectedVideoSource();
      armController.useFaceRecognition(true);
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
        launched = true;
      } catch (IOException ignored) {
        launched = false;
      }
    }
    if (gui != null) {
      gui.sendFeedback((launched ? "Opened browser bridge: " : "Open in Chrome (copied to clipboard): ") + url + "\n");
    }
  }

  private void selectBtnActionPerformed(java.awt.event.ActionEvent evt) {
    FileNameExtensionFilter filter = new FileNameExtensionFilter(
      SixDOFArmResources.getString("CLASSIFIER_FILE_DESCRIPTION"),
      SixDOFArmResources.getString("CLASSIFIER_FILE_EXTENSION"),
      "onnx"
    );
    File file;
    File dir;
    final JFileChooser fc = new JFileChooser();
    fc.setDialogTitle(SixDOFArmResources.getString("CLASSIFIER_FILE_SELECTION"));
    fc.setFileFilter(filter);
    boolean proceed;

    String filename = classifierFilename.getText();
    if (filename != null) {
      dir = new File(FileUtils.expandFileName(filename));
      if (dir.exists()) {
        fc.setCurrentDirectory(dir);
      }
    }
    do {
      int returnVal = fc.showOpenDialog(this);
      if (returnVal == JFileChooser.APPROVE_OPTION) {
        file = fc.getSelectedFile();
        if (file.exists()) {
          proceed = true;
        } else {
          proceed = false;
          gui.showError(String.format(
            SixDOFArmResources.getString("ERROR_FILE_DOES_NOT_EXIST"),
            file.getAbsolutePath()));
        }
        if (proceed) {
          classifierFilename.setText(file.getAbsolutePath());
          armController.setClassifierFilePath(file.getAbsolutePath());
        }
      } else {
        break;
      }
    } while (!proceed);
  }

  private void playStopBtnActionPerformed(java.awt.event.ActionEvent evt) {
    useFaceRecognition = !useFaceRecognition;
    setPlayStopBtn();
    if (useFaceRecognition) {
      applySelectedVideoSource();
    }
    armController.useFaceRecognition(useFaceRecognition);
  }

  private JTextField classifierFilename;
  private JLabel classifierFilenameLabel;
  private JPanel innerTab;
  private JButton playStopBtn;
  private JButton selectBtn;
  private JPanel videoControlPanel;
  private JPanel sourceControlPanel;
  private JLabel sourceLabel;
  private JComboBox<String> sourceCombo;
  private JTextField sourceDetailField;
  private JButton openBridgeBtn;
  private VideoCanvas videoCanvas;

  public void setVideoFrame(BufferedImage frame) {
    if (videoCanvas != null) {
      videoCanvas.setFrame(frame);
    }
  }

  public void videoHasStopped() {
    Runnable reset = () -> {
      useFaceRecognition = false;
      setPlayStopBtn();
      if (videoCanvas != null) {
        videoCanvas.setFrame(noVideoImage);
      }
    };
    if (SwingUtilities.isEventDispatchThread()) {
      reset.run();
    } else {
      SwingUtilities.invokeLater(reset);
    }
  }

  public boolean useFaceRecognition() {
    return useFaceRecognition;
  }

  public void setUseFaceRecognition(boolean use) {
    useFaceRecognition = use;
    setPlayStopBtn();
    if (useFaceRecognition) {
      applySelectedVideoSource();
    }
    armController.useFaceRecognition(useFaceRecognition);
  }

  public void setVideoSource(String mode, int cameraIndex, String streamUrl, String bridgeUrl) {
    updatingSourceUi = true;
    try {
      if (streamUrl != null) {
        cachedStreamUrl = streamUrl;
      }
      if (bridgeUrl != null && !bridgeUrl.isBlank()) {
        cachedBridgeUrl = bridgeUrl;
      }
      FaceRecognitionDevice.VideoSourceMode parsed = FaceRecognitionDevice.VideoSourceMode.parse(mode);
      if (parsed == FaceRecognitionDevice.VideoSourceMode.BROWSER_BRIDGE) {
        sourceCombo.setSelectedIndex(IDX_BROWSER_BRIDGE);
      } else if (parsed == FaceRecognitionDevice.VideoSourceMode.STREAM_URL) {
        sourceCombo.setSelectedIndex(IDX_STREAM_URL);
      } else {
        sourceCombo.setSelectedIndex(cameraIndex == 1 ? IDX_USB_1 : IDX_USB_0);
      }
      updateSourceDetailUi();
    } finally {
      updatingSourceUi = false;
    }
  }

  public String getClassifierFilename() {
    if (classifierFilename != null) {
      return classifierFilename.getText();
    }
    return null;
  }

  public void setClassifierFilename(String classifierFilename) {
    if (classifierFilename != null) {
      this.classifierFilename.setText(classifierFilename);
    }
  }

  private void setPlayStopBtn() {
    if (playStopBtn != null) {
      java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle(
              "it/gftblues/sixdofarm/SixDOFArm"
      );
      if (useFaceRecognition) {
        playStopBtn.setIcon(
                new ImageIcon(SixDOFArmControllerGUI.class.getResource(
                        STOP_ICON
                )));
        playStopBtn.setToolTipText(
                bundle.getString("TAB_VIDEO_STOP_BTN")
        );
      } else {
        enablePlayStopBtn();
        playStopBtn.setIcon(
                new ImageIcon(SixDOFArmControllerGUI.class.getResource(
                        PLAY_ICON
                )));
        playStopBtn.setToolTipText(bundle.getString("TAB_VIDEO_PLAY_BTN"));
      }
    }
  }
}
