package it.gftblues.sixdofarm;

/**
 * This file is part of Pierin-oh!
 * 
 * Pierin-oh! is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Pierin-oh! is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright 2020 Gabriele Tafuro
 */

import com.formdev.flatlaf.FlatLightLaf;
import it.gftblues.sixdofarm.ai.GeminiCliAssistant;
import it.gftblues.sixdofarm.controllers.FaceRecognitionDevice;
import it.gftblues.sixdofarm.controllers.FaceRecognitionDeviceListener;
import it.gftblues.sixdofarm.controllers.GameController;
import it.gftblues.sixdofarm.controllers.GameControllerListener;
import it.gftblues.sixdofarm.controllers.SerialCommunicator;
import it.gftblues.sixdofarm.controllers.SerialCommunicatorListener;
import it.gftblues.sixdofarm.joints.Clamp;
import it.gftblues.sixdofarm.joints.Elbow;
import it.gftblues.sixdofarm.joints.Joint;
import it.gftblues.sixdofarm.joints.Shoulder;
import it.gftblues.sixdofarm.joints.Wrist;
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import it.gftblues.sixdofarm.vision.WorkspaceCalibrator;
import it.gftblues.sixdofarm.ui.SixDOFArmControllerGUI;
import it.gftblues.sixdofarm.ui.SixDOFArmControllerUI;
import it.gftblues.sixdofarm.ui.SixDOFArmResources;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import javax.imageio.ImageIO;

/**
 * The {@code SixDOFArmController} coordinates arm state, kinematics, collision
 * checking, serial dispatching, input devices, and {@code .piho} execution.
 *
 * @author Gabriele Tafuro
 */
public class SixDOFArmController
        implements SixDOFArmControllerInterface,
                   SerialCommunicatorListener,
                   GameControllerListener,
                   FaceRecognitionDeviceListener {

  private static final String APPLICATION_NAME = "Pierin-oh";
  private static final String LOG_FILE = "Pierin-oh.log";

  /**
   * Exponential moving average factor (0..1) and deadband (degrees) for face tracking.
   */
  private static final double FACE_EMA_ALPHA = 0.25d;
  private static final int FACE_DEADBAND_DEG = 3;

  private SixDOFArmControllerUI ui;
  private final SerialCommunicator comm;
  private final GameController gameController;
  private final FaceRecognitionDevice recognizer;
  private final ConfigurationStore configStore;

  private final ArmState armState;
  private final CollisionDetector collisionDetector;
  private final SensorRegistry sensorRegistry;
  private final Dispatcher dispatcher;
  private final ProgramExecutor programExecutor;
  private final GeminiCliAssistant geminiAssistant;
  private volatile WorkspaceCalibrator workspaceCalibrator;
  private final AtomicReference<BufferedImage> latestCameraFrame = new AtomicReference<>(null);

  private SixDOFArmConfiguration config;

  private int oldGameControllerX = 0;
  private int oldGameControllerY = 0;
  private int oldGameControllerClamp = 0;
  private double smoothedFaceX = Double.NaN;
  private double smoothedFaceY = Double.NaN;
  private int lastFaceX = Integer.MIN_VALUE;
  private int lastFaceY = Integer.MIN_VALUE;
  private final Map<String, Long> lastAnalogEventMs = new ConcurrentHashMap<>();

  private volatile boolean useGameControllers = false;
  private volatile boolean useFaceRecognition = false;

  private static final Map<String, Joint> joints = createJoints();
  private static final Logger logger = Logger.getLogger(APPLICATION_NAME);
  private FileHandler loggerFile;

  private static Map<String, Joint> createJoints() {
    Map<String, Joint> jnts = new HashMap<>();
    Joint joint;
    joint = new Shoulder();
    jnts.put(joint.getName(), joint);
    joint = new Elbow();
    jnts.put(joint.getName(), joint);
    joint = new Wrist();
    jnts.put(joint.getName(), joint);
    joint = new Clamp();
    jnts.put(joint.getName(), joint);
    return Collections.unmodifiableMap(jnts);
  }

  public static Map<String, Joint> getJoints() {
    return joints;
  }

  /**
   * Production constructor initializing all hardware controllers and loading
   * configuration from {@code ~/Pierin-oh.conf.properties}.
   */
  public SixDOFArmController() {
    this(
            new SerialCommunicator(),
            new GameController(),
            null,
            new ConfigurationStore(Path.of(System.getProperty("user.home"), APPLICATION_NAME + ".conf.properties")),
            true
    );
  }

  /**
   * Dependency-injected constructor suitable for unit tests and headless
   * environments. Any optional device ({@code gameController}, {@code recognizer})
   * may be {@code null}.
   */
  public SixDOFArmController(
          SerialCommunicator comm,
          GameController gameController,
          FaceRecognitionDevice recognizer,
          ConfigurationStore configStore
  ) {
    this(comm, gameController, recognizer, configStore, false);
  }

  private SixDOFArmController(
          SerialCommunicator comm,
          GameController gameController,
          FaceRecognitionDevice recognizer,
          ConfigurationStore configStore,
          boolean autoCreateRecognizer
  ) {
    this.configStore = configStore != null
            ? configStore
            : new ConfigurationStore(Path.of(System.getProperty("user.home"), APPLICATION_NAME + ".conf.properties"));
    this.config = this.configStore.load();

    this.armState = new ArmState(config.getLastKnownPose());
    this.collisionDetector = new CollisionDetector();
    syncCollisionDetectorGeometry();

    this.sensorRegistry = new SensorRegistry();
    this.sensorRegistry.registerProvider("connected", () -> isArmConnected() ? 1.0d : 0.0d);

    this.comm = comm;
    this.dispatcher = new Dispatcher(this);
    this.dispatcher.setSensorRegistry(this.sensorRegistry);
    this.dispatcher.setTimeBetweenCommands(config.getTimeBetweenCommands());
    this.dispatcher.setAckTimeoutMs(config.getAckTimeoutMs());
    this.dispatcher.setSimulation(config.isSimulationMode());
    if (this.comm != null) {
      this.comm.addListener(this);
      this.dispatcher.setComm(this.comm);
    }

    this.useGameControllers = config.isGamepadEnabled();
    this.gameController = gameController;
    if (this.gameController != null) {
      if (!this.gameController.getControllerNames().isEmpty()) {
        useGameControllers = true;
      }
      this.gameController.setOnControllersChanged(() -> {
        if (ui != null) {
          ui.refreshGameControllers();
        }
      });
      this.gameController.addListener(this);
    }

    if (recognizer != null) {
      this.recognizer = recognizer;
    } else if (autoCreateRecognizer) {
      this.recognizer = new FaceRecognitionDevice(config.getOpencvClassifierPathname());
    } else {
      this.recognizer = null;
    }
    if (this.recognizer != null) {
      this.recognizer.setVideoSourceMode(
              FaceRecognitionDevice.VideoSourceMode.parse(config.getVideoSourceMode()));
      this.recognizer.setCameraIndex(config.getVideoCameraIndex());
      this.recognizer.setStreamUrl(config.getVideoStreamUrl());
      this.recognizer.setBridgePort(config.getVideoBridgePort());
      this.recognizer.setStatusConsumer(msg -> notifyMessage(msg + "\n"));
      this.recognizer.addFaceRecognitionDeviceListener(this);
    }

    this.programExecutor = new ProgramExecutor(this);
    this.geminiAssistant = new GeminiCliAssistant();
    this.geminiAssistant.setConfiguredCliPath(config.getGeminiCliPath());
    this.geminiAssistant.setModel(config.getGeminiModel());
    this.workspaceCalibrator = WorkspaceCalibrator.deserialize(config.getWorkspaceCalibration());
  }

  private void setLogger() {
    String path = config.getLogFilePathname();
    if (path == null || path.isBlank()) {
      path = System.getProperty("user.home") + File.separator + LOG_FILE;
      config.setLogFilePathname(path);
      if (ui != null) {
        ui.setLogFilePathname(path);
      }
    }

    try {
      loggerFile = new FileHandler(path, true);
      loggerFile.setFormatter(new SimpleFormatter());
      logger.addHandler(loggerFile);
      logger.info(SixDOFArmResources.getString("LOG_MESSAGE_PIERINHO_STARTED"));
    } catch (IOException | SecurityException ex) {
      Logger.getLogger(SixDOFArmController.class.getName())
              .log(Level.SEVERE, "Could not initialize log file handler: " + path, ex);
    }
  }

  private void syncCollisionDetectorGeometry() {
    collisionDetector.setBaseHeight(config.getBaseHeight());
    collisionDetector.setShoulderLength(config.getShoulderLength());
    collisionDetector.setElbowLength(config.getElbowLength());
    collisionDetector.setClampLength(config.getClampLength());
    collisionDetector.setFloorMargin(config.getFloorMargin());
    collisionDetector.setBaseRadius(config.getBaseRadius());
  }

  private int calibrateAngle(String action, int logicalDeg) {
    return config.getCalibration(action).toServoAngle(logicalDeg);
  }

  private void sendToPort(String command) {
    dispatcher.addCommand(command);
  }

  private void sendLiveToPort(String channelKey, String command) {
    dispatcher.addLiveCommand(channelKey, command);
  }

  @Override
  public String[] getSerialPortNames() {
    if (comm != null) {
      List<String> ports = comm.getPortList();
      if (ports != null && !ports.isEmpty()) {
        return ports.toArray(new String[0]);
      }
    }
    return new String[]{SixDOFArmResources.getString("NO_PORT_AVAILABLE")};
  }

  @Override
  public String getNoPortAvailableString() {
    return SixDOFArmResources.getString("NO_PORT_AVAILABLE");
  }

  @Override
  public void setUI(SixDOFArmControllerUI ui) {
    this.ui = ui;
    ui.setSerialPortNames(getSerialPortNames());
    ui.setSerialDataRates(Arrays.stream(SerialCommunicator.PORT_SPEEDS)
            .mapToObj(String::valueOf)
            .toArray(String[]::new));
    ui.setSerialDataBits(Arrays.stream(SerialCommunicator.DATA_BITS)
            .mapToObj(String::valueOf)
            .toArray(String[]::new));
    ui.setSerialParities(getNames(SerialCommunicator.Parity.class));
    ui.setSerialStopBits(Arrays.stream(SerialCommunicator.STOP_BIT)
            .mapToObj(String::valueOf)
            .toArray(String[]::new));
  }

  @Override
  public String getSerialPortName() {
    String preferred = config.getSerialPortName();
    if (preferred != null && !preferred.isBlank()) {
      for (String avail : getSerialPortNames()) {
        if (preferred.equals(avail)) {
          return preferred;
        }
      }
    }
    return comm != null ? comm.getComPortName() : null;
  }

  private void captureSerialSettingsFromUI() {
    if (ui == null) {
      return;
    }
    try {
      String port = ui.getSerialPortName();
      if (port != null && !port.isBlank() && !port.equals(getNoPortAvailableString())) {
        config.setSerialPortName(port);
      }
      int rate = ui.getSerialDataRate();
      if (rate > 0) {
        config.setSerialDataRate(rate);
      }
      config.setSerialDataBits(ui.getSerialDataBit());
      SerialCommunicator.Parity parity = ui.getSerialParity();
      if (parity != null) {
        config.setSerialParity(parity.name());
      }
      config.setSerialStopBits(ui.getSerialStopBit());
      config.setSerialTimeout(ui.getSerialTimeout());
    } catch (Exception ignored) {
      // Ignore transient UI formatting issues during early init/shutdown
    }
  }

  private void persistConfigurationQuietly() {
    try {
      configStore.save(config);
    } catch (IOException ex) {
      logger.log(Level.WARNING, "Could not persist configuration", ex);
    }
  }

  @Override
  public void connectArm() {
    if (comm == null) {
      return;
    }
    try {
      captureSerialSettingsFromUI();
      comm.setComPortName(ui.getSerialPortName());
      comm.setDataBit(ui.getSerialDataBit());
      comm.setDataRate(ui.getSerialDataRate());
      comm.setParity(ui.getSerialParity());
      comm.setStopBit(ui.getSerialStopBit());
      comm.setTimeOut(ui.getSerialTimeout());
      comm.connect();
      if (isSimulationMode()) {
        setSimulationMode(false);
        if (ui != null) {
          ui.setSimulationMode(false);
        }
      } else {
        persistConfigurationQuietly();
      }
      notifyMessage("Connected to " + comm.getComPortName() + " @ " + comm.getDataRate() + " baud.\n");
      moveToStartPosition();
    } catch (Exception ex) {
      logger.log(Level.WARNING, "Failed to connect to serial port " + comm.getComPortName(), ex);
      notifyError(String.format(
              SixDOFArmResources.getString("MSG_COULD_NOT_CONNECT_TO"),
              comm.getComPortName()
      ));
    }
  }

  public String getExistingLabel(String label) {
    return SixDOFArmResources.getString(label);
  }

  @Override
  public void disconnectArm() {
    this.useGameControllers = false;
    if (ui != null) {
      ui.setGameControllerEnabled(false);
    }
    this.useFaceRecognition = false;
    if (recognizer != null) {
      recognizer.stopRecognition();
    }
    if (ui != null) {
      ui.setUseFaceRecognition(false);
    }
    if (isArmConnected()) {
      moveToOffPosition();
    }
    if (comm != null) {
      comm.close();
    }
  }

  @Override
  public boolean isArmConnected() {
    return comm != null && comm.isConnected();
  }

  public void moveToStartPosition() {
    boolean prevUseGameCtrlrs = this.useGameControllers;
    this.useGameControllers = false;

    if (ui != null) {
      ui.showWarningMessage(SixDOFArmResources.getString("MSG_STAND_CLEAR"));
    }

    armState.setPose(ArmPose.HOME);
    moveElbowVertically(0);
    moveWristVertically(0);
    moveShoulderVertically(0);

    moveElbowVertically(90);
    moveWristVertically(-90);
    moveShoulderVertically(90);

    moveShoulderHorizontally(0);

    rotateWrist(-20);
    rotateWrist(20);
    rotateWrist(0);

    Joint clamp = joints.get("clamp");
    PierinhoCommand pc = clamp.getCommands().get(Clamp.ACTION_CS);
    setClamp(pc.getMin());
    setClamp(pc.getMax());
    setClamp((pc.getMax() + pc.getMin()) / 2);

    this.useGameControllers = prevUseGameCtrlrs;
  }

  /**
   * Moves the arm safely into its folded parking pose and records the pose in
   * configuration for smoother restarts.
   */
  @Override
  public void moveToOffPosition() {
    if (moveToPose(ArmPose.PARK)) {
      config.setLastKnownPose(ArmPose.PARK);
      relaxServos();
    }
  }

  @Override
  public void relaxServos() {
    sendToPort(PierinhoLanguage.ACTION_RELAX);
  }

  @Override
  public boolean isSimulationMode() {
    return dispatcher != null && dispatcher.isSimulation();
  }

  @Override
  public void setSimulationMode(boolean enabled) {
    config.setSimulationMode(enabled);
    if (dispatcher != null) {
      dispatcher.setSimulation(enabled);
    }
    persistConfigurationQuietly();
  }

  @Override
  public ArmPose getCurrentPose() {
    return armState.getPose();
  }

  @Override
  public boolean moveToPose(ArmPose target) {
    if (target == null) {
      return false;
    }
    ArmPose current = armState.getPose();
    if (collisionDetector.collision(current, target)) {
      double pos = collisionDetector.verticalDistance(
              target.getShoulderVertical(),
              target.getElbowVertical(),
              target.getWristVertical()
      );
      if (ui != null) {
        ui.showError(String.format(
                SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
                pos
        ));
      }
      return false;
    }

    armState.setPose(target);
    config.setLastKnownPose(target);

    String cmd = String.format(
            "MOVE %d,%d,%d,%d,%d,%d",
            calibrateAngle(Shoulder.ACTION_SH, target.getShoulderHorizontal()),
            calibrateAngle(Shoulder.ACTION_SV, target.getShoulderVertical()),
            calibrateAngle(Elbow.ACTION_EV, target.getElbowVertical()),
            calibrateAngle(Wrist.ACTION_WR, target.getWristRotation()),
            calibrateAngle(Wrist.ACTION_WV, target.getWristVertical()),
            calibrateAngle(Clamp.ACTION_CS, target.getClamp())
    );
    sendToPort(cmd);

    if (ui != null) {
      ui.setShoulderHorizontalPosition(target.getShoulderHorizontal());
      ui.setShoulderVerticalPosition(target.getShoulderVertical());
      ui.setElbowVerticalPosition(target.getElbowVertical());
      ui.setWristRotationalPosition(target.getWristRotation());
      ui.setWristVerticalPosition(target.getWristVertical());
      ui.setClampAperturePosition(target.getClamp());
    }
    return true;
  }

  @Override
  public boolean moveToCartesian(double x, double y, double z, double pitchDeg) {
    Optional<ArmPose> solved = InverseKinematics.solve(
            x, y, z, pitchDeg, armState.getPose(), collisionDetector
    );
    if (solved.isEmpty()) {
      return false;
    }
    return moveToPose(solved.get());
  }

  @Override
  public void setSpeed(int speedPercent) {
    int clamped = Math.max(PierinhoLanguage.SPEED_MIN, Math.min(PierinhoLanguage.SPEED_MAX, speedPercent));
    sendToPort(PierinhoLanguage.ACTION_SPEED + clamped);
  }

  @Override
  public void moveShoulderHorizontally(int deg) {
    moveShoulderHorizontally(deg, false);
  }

  private void moveShoulderHorizontally(int deg, boolean live) {
    armState.updateShoulderHorizontal(deg);
    int servoAngle = calibrateAngle(Shoulder.ACTION_SH, deg);
    String cmd = Shoulder.ACTION_SH + servoAngle;
    if (live) {
      sendLiveToPort(Shoulder.ACTION_SH, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setShoulderHorizontalPosition(deg);
    }
  }

  @Override
  public boolean moveShoulderVertically(int deg) {
    return moveShoulderVertically(deg, false);
  }

  private boolean moveShoulderVertically(int deg, boolean live) {
    ArmPose current = armState.getPose();
    ArmPose candidate = current.withShoulderVertical(deg);
    if (collisionDetector.collision(current, candidate)) {
      double pos = collisionDetector.verticalDistance(
              deg,
              current.getElbowVertical(),
              current.getWristVertical()
      );
      String msg = String.format(
              SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
              pos
      );
      if (ui != null) {
        if (live) {
          ui.sendFeedback(msg + "\n");
        } else {
          ui.showError(msg);
        }
      }
      return false;
    }
    armState.setPose(candidate);
    int servoAngle = calibrateAngle(Shoulder.ACTION_SV, deg);
    String cmd = Shoulder.ACTION_SV + servoAngle;
    if (live) {
      sendLiveToPort(Shoulder.ACTION_SV, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setShoulderVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public boolean moveElbowVertically(int deg) {
    return moveElbowVertically(deg, false);
  }

  private boolean moveElbowVertically(int deg, boolean live) {
    ArmPose current = armState.getPose();
    ArmPose candidate = current.withElbowVertical(deg);
    if (collisionDetector.collision(current, candidate)) {
      double pos = collisionDetector.verticalDistance(
              current.getShoulderVertical(),
              deg,
              current.getWristVertical()
      );
      String msg = String.format(
              SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
              pos
      );
      if (ui != null) {
        if (live) {
          ui.sendFeedback(msg + "\n");
        } else {
          ui.showError(msg);
        }
      }
      return false;
    }
    armState.setPose(candidate);
    int servoAngle = calibrateAngle(Elbow.ACTION_EV, deg);
    String cmd = Elbow.ACTION_EV + servoAngle;
    if (live) {
      sendLiveToPort(Elbow.ACTION_EV, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setElbowVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public boolean moveWristVertically(int deg) {
    return moveWristVertically(deg, false);
  }

  private boolean moveWristVertically(int deg, boolean live) {
    ArmPose current = armState.getPose();
    ArmPose candidate = current.withWristVertical(deg);
    if (collisionDetector.collision(current, candidate)) {
      double pos = collisionDetector.verticalDistance(
              current.getShoulderVertical(),
              current.getElbowVertical(),
              deg
      );
      String msg = String.format(
              SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
              pos
      );
      if (ui != null) {
        if (live) {
          ui.sendFeedback(msg + "\n");
        } else {
          ui.showError(msg);
        }
      }
      return false;
    }
    armState.setPose(candidate);
    int servoAngle = calibrateAngle(Wrist.ACTION_WV, deg);
    String cmd = Wrist.ACTION_WV + servoAngle;
    if (live) {
      sendLiveToPort(Wrist.ACTION_WV, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setWristVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public void closeClamp() {
    armState.updateClamp(Clamp.MAX);
    sendToPort(Clamp.ACTION_CC);
    if (ui != null) {
      ui.setClampAperturePosition(Clamp.MAX);
    }
  }

  @Override
  public void openClamp() {
    armState.updateClamp(Clamp.MIN);
    sendToPort(Clamp.ACTION_CO);
    if (ui != null) {
      ui.setClampAperturePosition(Clamp.MIN);
    }
  }

  @Override
  public void setClamp(int degrees) {
    setClamp(degrees, false);
  }

  private void setClamp(int degrees, boolean live) {
    armState.updateClamp(degrees);
    int servoAngle = calibrateAngle(Clamp.ACTION_CS, degrees);
    String cmd = Clamp.ACTION_CS + servoAngle;
    if (live) {
      sendLiveToPort(Clamp.ACTION_CS, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setClampAperturePosition(degrees);
    }
  }

  @Override
  public void rotateWrist(int rotation) {
    rotateWrist(rotation, false);
  }

  private void rotateWrist(int rotation, boolean live) {
    armState.updateWristRotation(rotation);
    int servoAngle = calibrateAngle(Wrist.ACTION_WR, rotation);
    String cmd = Wrist.ACTION_WR + servoAngle;
    if (live) {
      sendLiveToPort(Wrist.ACTION_WR, cmd);
    } else {
      sendToPort(cmd);
    }
    if (ui != null) {
      ui.setWristRotationalPosition(rotation);
    }
  }

  @Override
  public void sendCommand(String command) {
    sendToPort(command);
  }

  @Override
  public void searchForGameControllers() {
    if (gameController != null) {
      gameController.searchForControllers();
    }
  }

  @Override
  public Set<String> getGameControllerNames() {
    return gameController != null ? gameController.getControllerNames() : Collections.emptySet();
  }

  @Override
  public void enableGameControllers(boolean enable) {
    useGameControllers = enable;
    config.setGamepadEnabled(enable);
    persistConfigurationQuietly();
  }

  @Override
  public boolean areGameControllersEnabled() {
    return useGameControllers;
  }

  @Override
  public boolean startBrowserGamepadBridge() {
    if (gameController == null) {
      return false;
    }
    boolean started = gameController.startBrowserBridge();
    if (started) {
      useGameControllers = true;
      notifyMessage("Browser gamepad bridge listening at " + gameController.getBrowserBridgeUrl()
              + " — open this URL in Chrome and press a button on your gamepad.\n");
      if (ui != null) {
        ui.setGameControllerEnabled(true);
        ui.refreshGameControllers();
      }
    }
    return started;
  }

  @Override
  public void stopBrowserGamepadBridge() {
    if (gameController != null) {
      gameController.stopBrowserBridge();
      if (ui != null) {
        ui.refreshGameControllers();
      }
    }
  }

  @Override
  public boolean isBrowserGamepadBridgeRunning() {
    return gameController != null && gameController.isBrowserBridgeRunning();
  }

  @Override
  public String getBrowserGamepadBridgeUrl() {
    return gameController != null
            ? gameController.getBrowserBridgeUrl()
            : "http://localhost:8766";
  }

  @Override
  public void setGamepadInvertAxis(String axis, boolean inverted) {
    if (axis == null) {
      return;
    }
    switch (axis.trim().toUpperCase()) {
      case "SH":
        config.setGamepadInvertSH(inverted);
        break;
      case "SV":
        config.setGamepadInvertSV(inverted);
        break;
      case "EV":
        config.setGamepadInvertEV(inverted);
        break;
      case "WR":
        config.setGamepadInvertWR(inverted);
        break;
      case "WV":
        config.setGamepadInvertWV(inverted);
        break;
      case "CS":
        config.setGamepadInvertClamp(inverted);
        break;
      default:
        break;
    }
    persistConfigurationQuietly();
  }

  @Override
  public void updateWindowPreferences(int width, int height, int selectedTab) {
    config.setWindowWidth(width);
    config.setWindowHeight(height);
    config.setLastSelectedTab(selectedTab);
  }

  @Override
  public BufferedImage getLatestCameraFrame() {
    BufferedImage src = latestCameraFrame.get();
    return copyBufferedImage(src);
  }

  private static BufferedImage copyBufferedImage(BufferedImage src) {
    if (src == null) {
      return null;
    }
    BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = copy.createGraphics();
    try {
      g.drawImage(src, 0, 0, null);
    } finally {
      g.dispose();
    }
    return copy;
  }

  @Override
  public WorkspaceCalibrator getWorkspaceCalibrator() {
    return workspaceCalibrator;
  }

  @Override
  public void setWorkspaceCalibrator(WorkspaceCalibrator calibrator) {
    this.workspaceCalibrator = calibrator;
    config.setWorkspaceCalibration(calibrator != null ? calibrator.serialize() : "");
    persistConfigurationQuietly();
  }

  @Override
  public String getGeminiCliPath() {
    return config.getGeminiCliPath();
  }

  @Override
  public void setGeminiCliPath(String path) {
    config.setGeminiCliPath(path);
    geminiAssistant.setConfiguredCliPath(path);
    persistConfigurationQuietly();
  }

  @Override
  public String getGeminiModel() {
    return config.getGeminiModel();
  }

  @Override
  public void setGeminiModel(String model) {
    config.setGeminiModel(model);
    geminiAssistant.setModel(model);
    persistConfigurationQuietly();
  }

  @Override
  public GeminiCliAssistant.AssistantResult generateProgramFromPrompt(
          String instruction,
          boolean includeCameraSnapshot
  ) {
    Path snapshotFile = null;
    int imgW = 0;
    int imgH = 0;
    if (includeCameraSnapshot) {
      BufferedImage frame = getLatestCameraFrame();
      if (frame != null) {
        try {
          Path snapDir = Path.of(System.getProperty("java.io.tmpdir"), "pierinoh-snapshots");
          Files.createDirectories(snapDir);
          snapshotFile = snapDir.resolve("camera_snapshot.png");
          ImageIO.write(frame, "png", snapshotFile.toFile());
          imgW = frame.getWidth();
          imgH = frame.getHeight();
        } catch (IOException ex) {
          logger.log(Level.WARNING, "Unable to save camera snapshot for AI Assistant", ex);
          snapshotFile = null;
        }
      }
    }

    ArmPose pose = armState.getPose();
    double[] xyz = InverseKinematics.forwardKinematics(pose, collisionDetector);
    return geminiAssistant.generateAndVerify(
            instruction,
            pose,
            xyz,
            sensorRegistry.getAllReadings(),
            snapshotFile,
            imgW,
            imgH,
            workspaceCalibrator,
            this::verifyProgram
    );
  }

  @Override
  public boolean isGamepadAxisInverted(String axis) {
    if (axis == null) {
      return false;
    }
    switch (axis.trim().toUpperCase()) {
      case "SH": return config.isGamepadInvertSH();
      case "SV": return config.isGamepadInvertSV();
      case "EV": return config.isGamepadInvertEV();
      case "WR": return config.isGamepadInvertWR();
      case "WV": return config.isGamepadInvertWV();
      case "CS": return config.isGamepadInvertClamp();
      default: return false;
    }
  }

  @Override
  public void notifyUIReady() {
    String selectedPort = getSerialPortName();
    if (selectedPort != null) {
      ui.setSerialPortName(selectedPort);
    }
    ui.setSerialDataRate(config.getSerialDataRate());
    ui.setSerialDataBit(config.getSerialDataBits());
    SerialCommunicator.Parity parity;
    try {
      parity = SerialCommunicator.Parity.valueOf(config.getSerialParity());
    } catch (IllegalArgumentException ex) {
      parity = SerialCommunicator.Parity.None;
    }
    ui.setSerialParity(parity);
    ui.setSerialStopBit(config.getSerialStopBits());
    ui.setSerialTimeout(config.getSerialTimeout());
    ui.setSimulationMode(config.isSimulationMode());

    ui.setTimeBetweenCommands(config.getTimeBetweenCommands());
    ui.setLogFilePathname(config.getLogFilePathname());
    ui.setClassifierFilename(config.getOpencvClassifierPathname());
    ui.setVideoSource(
            config.getVideoSourceMode(),
            config.getVideoCameraIndex(),
            config.getVideoStreamUrl(),
            getVideoBridgeUrl()
    );
    ui.setUseFaceRecognition(useFaceRecognition);
    ui.setGameControllerEnabled(useGameControllers);
    ui.refreshGameControllers();
    ui.applyWindowPreferences(
            config.getWindowWidth(),
            config.getWindowHeight(),
            config.getLastSelectedTab()
    );

    ui.setGravity(config.getGravity());
    ui.setClampLength(config.getClampLength());
    ui.setElbowLength(config.getElbowLength());
    ui.setShoulderLength(config.getShoulderLength());
    ui.setBaseHeight(config.getBaseHeight());
    ui.setShoulderMaths(
            config.getMathShoulderMass(),
            config.getMathShoulderLength(),
            config.getMathShoulderTorque()
    );
    ui.setElbowMaths(
            config.getMathElbowMass(),
            config.getMathElbowLength(),
            config.getMathElbowTorque()
    );
    ui.setWristMaths(
            config.getMathWristMass(),
            config.getMathWristLength(),
            config.getMathWristTorque()
    );
    setLogger();
  }

  @Override
  public void useFaceRecognition(boolean use) {
    useFaceRecognition = use;
    if (recognizer == null) {
      if (use && ui != null) {
        ui.videoHasStopped();
      }
      useFaceRecognition = false;
      return;
    }
    if (useFaceRecognition) {
      smoothedFaceX = Double.NaN;
      smoothedFaceY = Double.NaN;
      if (!recognizer.isRunning()) {
        boolean started = recognizer.startRecognition();
        if (!started) {
          useFaceRecognition = false;
          if (ui != null) {
            ui.videoHasStopped();
          }
        }
      }
    } else {
      recognizer.stopRecognition();
      if (ui != null) {
        ui.videoHasStopped();
      }
    }
  }

  @Override
  public void setVideoSource(String mode, int cameraIndex, String streamUrl) {
    FaceRecognitionDevice.VideoSourceMode parsed = FaceRecognitionDevice.VideoSourceMode.parse(mode);
    config.setVideoSourceMode(parsed.name());
    config.setVideoCameraIndex(cameraIndex);
    config.setVideoStreamUrl(streamUrl);
    if (recognizer != null) {
      boolean wasRunning = recognizer.isRunning();
      if (wasRunning) {
        recognizer.stopRecognition();
      }
      recognizer.setVideoSourceMode(parsed);
      recognizer.setCameraIndex(cameraIndex);
      recognizer.setStreamUrl(streamUrl);
      if (wasRunning && useFaceRecognition) {
        boolean restarted = recognizer.startRecognition();
        if (!restarted) {
          useFaceRecognition = false;
          if (ui != null) {
            ui.videoHasStopped();
          }
        }
      }
    }
    persistConfigurationQuietly();
  }

  @Override
  public String getVideoBridgeUrl() {
    if (recognizer != null) {
      return recognizer.getBridgeUrl();
    }
    return "http://localhost:" + config.getVideoBridgePort();
  }

  @Override
  public void setClassifierFilePath(String absolutePath) {
    config.setOpencvClassifierPathname(absolutePath);
    if (recognizer != null) {
      recognizer.setClassifierName(absolutePath);
    }
    persistConfigurationQuietly();
  }

  @Override
  public void shutdown() {
    captureSerialSettingsFromUI();
    config.setGamepadEnabled(useGameControllers);
    config.setSimulationMode(isSimulationMode());
    useGameControllers = false;
    useFaceRecognition = false;
    if (programExecutor.isRunning()) {
      programExecutor.abort();
    }
    if (gameController != null) {
      gameController.shutdown();
    }
    if (recognizer != null) {
      recognizer.stopRecognition();
    }
    config.setLastKnownPose(armState.getPose());
    persistConfigurationQuietly();
    dispatcher.shutdown();
    if (comm != null && comm.isConnected()) {
      comm.close();
    }
    logger.log(Level.INFO, SixDOFArmResources.getString("LOG_MESSAGE_PIERINHO_STOPPED"));
    if (loggerFile != null) {
      logger.removeHandler(loggerFile);
      loggerFile.close();
    }
  }

  @Override
  public void notifyError(String message) {
    if (ui != null) {
      ui.showError(message);
    }
  }

  @Override
  public void notifyMessage(String message) {
    if (ui != null) {
      ui.sendFeedback(message);
    }
  }

  @Override
  public void analogActionPerformed(String component, float value) {
    long millis = System.currentTimeMillis();
    if (!(isArmConnected() || isSimulationMode())
            || !useGameControllers
            || component == null) {
      return;
    }
    Long prev = lastAnalogEventMs.get(component);
    if (prev != null && millis - prev <= 50L) {
      return;
    }
    lastAnalogEventMs.put(component, millis);

    ArmPose pose = armState.getPose();
    int shSign = config.isGamepadInvertSH() ? -1 : 1;
    int svSign = config.isGamepadInvertSV() ? -1 : 1;
    int evSign = config.isGamepadInvertEV() ? -1 : 1;
    int wrSign = config.isGamepadInvertWR() ? -1 : 1;
    int wvSign = config.isGamepadInvertWV() ? -1 : 1;

    if (GameController.COMPONENT_INC_SH.equals(component)) {
      int next = clampServo(pose.getShoulderHorizontal() + shSign * Math.round(value));
      if (next != pose.getShoulderHorizontal()) {
        moveShoulderHorizontally(next, true);
      }
    } else if (GameController.COMPONENT_INC_SV.equals(component)) {
      int next = clampServo(pose.getShoulderVertical() + svSign * Math.round(value));
      if (next != pose.getShoulderVertical()) {
        moveShoulderVertically(next, true);
      }
    } else if (GameController.COMPONENT_INC_EV.equals(component)) {
      int next = clampServo(pose.getElbowVertical() + evSign * Math.round(value));
      if (next != pose.getElbowVertical()) {
        moveElbowVertically(next, true);
      }
    } else if (GameController.COMPONENT_INC_WR.equals(component)) {
      int next = clampServo(pose.getWristRotation() + wrSign * Math.round(value));
      if (next != pose.getWristRotation()) {
        rotateWrist(next, true);
      }
    } else if (GameController.COMPONENT_INC_WV.equals(component)) {
      int next = clampServo(pose.getWristVertical() + wvSign * Math.round(value));
      if (next != pose.getWristVertical()) {
        moveWristVertically(next, true);
      }
    } else if (GameController.COMPONENT_SLIDER.equals(component)) {
      float adjusted = config.isGamepadInvertClamp() ? (1.0f - value) : value;
      int clamp = Math.round(adjusted * 70.0f) + 20;
      clamp = Math.max(Clamp.MIN, Math.min(Clamp.MAX, clamp));
      if (Math.abs(clamp - oldGameControllerClamp) > 2) {
        oldGameControllerClamp = clamp;
        setClamp(clamp, true);
      }
    } else if (GameController.COMPONENT_X_AXIS.equals(component)) {
      int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
      if (iValue >= -90 && iValue <= 90 && Math.abs(iValue - oldGameControllerX) > 5) {
        oldGameControllerX = iValue;
        moveShoulderHorizontally(-iValue * shSign, true);
      }
    } else if (GameController.COMPONENT_Y_AXIS.equals(component)) {
      int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
      if (iValue >= -90 && iValue <= 90 && Math.abs(iValue - oldGameControllerY) > 5) {
        oldGameControllerY = iValue;
        moveShoulderVertically(-iValue * svSign, true);
      }
    } else if (GameController.COMPONENT_Z_ROTATION.equals(component)) {
      int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
      if (iValue >= -90 && iValue <= 90) {
        rotateWrist(iValue * wrSign, true);
      }
    }
  }

  private static int clampServo(int deg) {
    return Math.max(-90, Math.min(90, deg));
  }

  @Override
  public void digitalActionPerformed(String component, boolean value) {
    if ((isArmConnected() || isSimulationMode()) && useGameControllers && component != null && value) {
      boolean invertClamp = config.isGamepadInvertClamp();
      if ("Button 0".equals(component)) {
        if (invertClamp) {
          closeClamp();
        } else {
          openClamp();
        }
      } else if ("Button 1".equals(component)) {
        if (invertClamp) {
          openClamp();
        } else {
          closeClamp();
        }
      }
    }
  }

  @Override
  public void actionPerformed(
          Point point,
          Dimension dimension,
          BufferedImage image
  ) {
    if (image != null) {
      latestCameraFrame.set(copyBufferedImage(image));
    }
    if (ui != null && image != null) {
      ui.setVideoFrame(image);
    }
    boolean facePresent = image != null
            && dimension != null
            && dimension.getWidth() > 0
            && dimension.getHeight() > 0;
    sensorRegistry.set("face_detected", facePresent ? 1.0d : 0.0d);
    if (!facePresent) {
      return;
    }

    int frameWidth = Math.max(1, image.getWidth());
    int frameHeight = Math.max(1, image.getHeight());
    double centerX = point.getX() + dimension.getWidth() / 2.0d;
    double centerY = point.getY() + dimension.getHeight() / 2.0d;

    double rawX = 90.0d - (centerX * 180.0d / frameWidth);
    double rawY = 90.0d - (centerY * 180.0d / frameHeight);
    sensorRegistry.set("face_x", rawX);
    sensorRegistry.set("face_y", rawY);

    if (!useFaceRecognition || !isArmConnected()) {
      return;
    }

    // Exponential moving average smoothing to eliminate servo jitter
    smoothedFaceX = Double.isNaN(smoothedFaceX)
            ? rawX
            : (FACE_EMA_ALPHA * rawX + (1.0d - FACE_EMA_ALPHA) * smoothedFaceX);
    smoothedFaceY = Double.isNaN(smoothedFaceY)
            ? rawY
            : (FACE_EMA_ALPHA * rawY + (1.0d - FACE_EMA_ALPHA) * smoothedFaceY);

    int x = (int) Math.round(smoothedFaceX);
    int y = (int) Math.round(smoothedFaceY);

    if (x >= -90 && x <= 90 && Math.abs(x - lastFaceX) >= FACE_DEADBAND_DEG) {
      lastFaceX = x;
      moveShoulderHorizontally(x, true);
    }
    if (y >= -90 && y <= 90 && Math.abs(y - lastFaceY) >= FACE_DEADBAND_DEG) {
      lastFaceY = y;
      moveShoulderVertically(y, true);
    }
  }

  public static void main(String[] args) {
    if (args != null && args.length > 0) {
      int exitCode = PierinhoCLI.run(args, System.out, System.err);
      System.exit(exitCode);
      return;
    }
    try {
      FlatLightLaf.setup();
    } catch (Throwable ex) {
      logger.log(Level.WARNING, "Unable to initialize FlatLaf Look & Feel, using default", ex);
    }
    SixDOFArmController pc = new SixDOFArmController();
    java.awt.EventQueue.invokeLater(() -> new SixDOFArmControllerGUI(pc).setVisible(true));
  }

  public static String[] getNames(Class<? extends Enum<?>> e) {
    return Arrays.stream(e.getEnumConstants())
            .map(Enum::name)
            .toArray(String[]::new);
  }

  public SixDOFArmConfiguration getConfiguration() {
    return new SixDOFArmConfiguration(config);
  }

  public void setConfiguration(SixDOFArmConfiguration config) {
    if (config != null) {
      this.config = new SixDOFArmConfiguration(config);
      syncCollisionDetectorGeometry();
      dispatcher.setTimeBetweenCommands(this.config.getTimeBetweenCommands());
      dispatcher.setAckTimeoutMs(this.config.getAckTimeoutMs());
    }
  }

  @Override
  public CollisionDetector getCollisionDetector() {
    return collisionDetector;
  }

  @Override
  public SensorRegistry getSensorRegistry() {
    return sensorRegistry;
  }

  public Dispatcher getDispatcher() {
    return dispatcher;
  }

  @Override
  public void saveConfiguration() {
    try {
      configStore.save(config);
      if (ui != null) {
        ui.showMessage("MSG_CONFIGURATION_SAVED");
      }
    } catch (IOException ex) {
      logger.log(Level.SEVERE, "Unable to save configuration file " + configStore.getConfigPath(), ex);
      if (ui != null) {
        ui.showError("Unable to save configuration: " + ex.getMessage());
      }
    }
  }

  @Override
  public void setMathShoulder(double mass, double length, double torque) {
    config.setMathShoulderMass(mass);
    config.setMathShoulderLength(length);
    config.setMathShoulderTorque(torque);
  }

  @Override
  public void setMathWrist(double mass, double length, double torque) {
    config.setMathWristMass(mass);
    config.setMathWristLength(length);
    config.setMathWristTorque(torque);
  }

  @Override
  public void setMathElbow(double mass, double length, double torque) {
    config.setMathElbowMass(mass);
    config.setMathElbowLength(length);
    config.setMathElbowTorque(torque);
  }

  @Override
  public void setClampLength(double len) {
    config.setClampLength(len);
    collisionDetector.setClampLength(len);
  }

  @Override
  public void setElbowLength(double len) {
    config.setElbowLength(len);
    collisionDetector.setElbowLength(len);
  }

  @Override
  public void setShoulderLength(double len) {
    config.setShoulderLength(len);
    collisionDetector.setShoulderLength(len);
  }

  @Override
  public void setBaseHeight(double len) {
    config.setBaseHeight(len);
    collisionDetector.setBaseHeight(len);
  }

  @Override
  public void setGravity(double gravity) {
    config.setGravity(gravity);
  }

  @Override
  public void setTimeBetweenCommands(int timeBetweenCommands) {
    config.setTimeBetweenCommands(timeBetweenCommands);
    dispatcher.setTimeBetweenCommands(timeBetweenCommands);
  }

  @Override
  public void setLogFilePathname(String pathname) {
    config.setLogFilePathname(pathname);
  }

  public boolean isSimulation() throws Exception {
    if (dispatcher == null) {
      throw new Exception(SixDOFArmResources.getString("EXEPTION_DISPATCHER_NOT_AVAILABLE"));
    }
    return dispatcher.isSimulation();
  }

  public void setSimulation(boolean simulation) throws Exception {
    if (dispatcher == null) {
      throw new Exception(SixDOFArmResources.getString("EXEPTION_DISPATCHER_NOT_AVAILABLE"));
    }
    dispatcher.setSimulation(simulation);
  }

  public void log(Level level, String msg) {
    logger.log(level, msg);
  }

  public void log(Level level, String msg, Object param1) {
    logger.log(level, SixDOFArmResources.getString(msg), param1);
  }

  @Override
  public PierinhoLanguage.VerificationResult verifyProgram(String program) {
    return PierinhoLanguage.verifyProgram(program, armState.getPose(), collisionDetector, sensorRegistry);
  }

  @Override
  public void runProgram(String program) {
    runProgram(program, null);
  }

  public void runProgram(String program, java.util.function.Consumer<String> printSink) {
    if (!isArmConnected() && !dispatcher.isSimulation()) {
      if (ui != null) {
        ui.showError("ERROR_NOT_YET_CONNECTED");
      }
      return;
    }
    programExecutor.start(program, ui, printSink);
  }

  @Override
  public void abortProgram() {
    programExecutor.abort();
  }

  @Override
  public boolean isProgramRunning() {
    return programExecutor.isRunning();
  }

  @Override
  public void emergencyStop() {
    dispatcher.sendEmergencyStop();
  }
}
