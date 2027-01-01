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
import it.gftblues.sixdofarm.ui.SixDOFArmControllerGUI;
import it.gftblues.sixdofarm.ui.SixDOFArmControllerUI;
import it.gftblues.sixdofarm.ui.SixDOFArmResources;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * The {@code SixDOFArmController} is the main class that governs the robotic
 * arm.
 * @author Gabriele Tafuro
 */
public class SixDOFArmController
        implements SixDOFArmControllerInterface,
                   SerialCommunicatorListener,
                   GameControllerListener,
                   FaceRecognitionDeviceListener {

  private static final String APPLICATION_NAME = "Pierin-oh";
  private static final String LOG_FILE = "Pierin-oh.log";
  private static final String LF = "\n";

  private SixDOFArmControllerUI ui;
  private final SerialCommunicator comm;
  private final GameController gameController = new GameController();

  private int oldGameControllerX = 0;
  private int oldGameControllerY = 0;
  private int oldGameControllerClamp = 0;
  private int lastFaceX = Integer.MIN_VALUE;
  private int lastFaceY = Integer.MIN_VALUE;
  private long prevMilliseconds = System.currentTimeMillis();

  private volatile boolean useGameControllers = false;
  private final FaceRecognitionDevice recognizer;
  private volatile boolean useFaceRecognition = false;

  private int lastShoulderHorPos;
  private int lastShoulderVerPos;
  private int lastElbowVerPos;
  private int lastWristVerPos;

  private CollisionDetector collisionDetector;
  private SixDOFArmConfiguration config;
  private Dispatcher dispatcher = null;

  private final AtomicBoolean programRunning = new AtomicBoolean(false);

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
    return jnts;
  }

  /**
   * Gets the joints of the robotic arm.
   * @return A {@code Map<String, Joint>} containing all joints.
   */
  public static Map<String, Joint> getJoints() {
    return joints;
  }

  /**
   * Constructor.
   */
  public SixDOFArmController() {
    loadConfiguration();
    Set<String> ctrlNames = gameController.getControllerNames();
    if (!ctrlNames.isEmpty()) {
      useGameControllers = true;
    }
    gameController.addListener(this);
    comm = new SerialCommunicator();
    comm.addListener(this);
    initialize();
    recognizer = new FaceRecognitionDevice(config.getOpencvClassifierPathname());
    recognizer.addFaceRecognitionDeviceListener(this);
  }

  /**
   * Sets the Pierin-oh! log file.
   */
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

  private void initialize() {
    collisionDetector = new CollisionDetector();
    collisionDetector.setBaseHeight(config.getBaseHeight());
    collisionDetector.setClampLength(config.getClampLength());
    collisionDetector.setElbowLength(config.getElbowLength());
    collisionDetector.setShoulderLength(config.getShoulderLength());
    dispatcher = new Dispatcher(this);
    dispatcher.setTimeBetweenCommands(config.getTimeBetweenCommands());
    dispatcher.setComm(comm);
  }

  private void sendToPort(String command) {
    dispatcher.addCommand(command);
  }

  @Override
  public String[] getSerialPortNames() {
    List<String> ports = comm.getPortList();
    if (ports != null && !ports.isEmpty()) {
      return ports.toArray(new String[0]);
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
    return comm.getComPortName();
  }

  @Override
  public void connectArm() {
    try {
      comm.setComPortName(ui.getSerialPortName());
      comm.setDataBit(ui.getSerialDataBit());
      comm.setDataRate(ui.getSerialDataRate());
      comm.setParity(ui.getSerialParity());
      comm.setStopBit(ui.getSerialStopBit());
      comm.setTimeOut(ui.getSerialTimeout());
      comm.connect();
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
    if (ui != null) {
      return SixDOFArmResources.getString(label);
    }
    return SixDOFArmResources.getString(label);
  }

  @Override
  public void disconnectArm() {
    this.useGameControllers = false;
    if (ui != null) {
      ui.setGameCOntrollerEnabled(false);
    }
    this.useFaceRecognition = false;
    recognizer.stopRecognition();
    if (ui != null) {
      ui.setUseFaceRecognition(false);
    }
    moveToOffPosition();
    comm.close();
  }

  @Override
  public boolean isArmConnected() {
    return comm != null && comm.isConnected();
  }

  /**
   * Moves the arm to its start position.
   */
  public void moveToStartPosition() {
    boolean prevUseGameCtrlrs = this.useGameControllers;
    this.useGameControllers = false;

    if (ui != null) {
      ui.showWarningMessage(SixDOFArmResources.getString("MSG_STAND_CLEAR"));
    }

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

  @Override
  public void moveShoulderHorizontally(int deg) {
    lastShoulderHorPos = deg;
    sendToPort(Shoulder.ACTION_SH + (-lastShoulderHorPos));
    if (ui != null) {
      ui.setShoulderHorizontalPosition(deg);
    }
  }

  @Override
  public boolean moveShoulderVertically(int deg) {
    if (collisionDetector.collision(
            lastShoulderVerPos, lastElbowVerPos, lastWristVerPos,
            deg, lastElbowVerPos, lastWristVerPos)) {
      double pos = collisionDetector.verticalDistance(
              deg,
              lastElbowVerPos,
              lastWristVerPos
      );
      if (ui != null) {
        ui.showError(String.format(
                SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
                pos
        ));
      }
      return false;
    }
    lastShoulderVerPos = deg;
    sendToPort(Shoulder.ACTION_SV + (-lastShoulderVerPos));
    if (ui != null) {
      ui.setShoulderVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public boolean moveElbowVertically(int deg) {
    if (collisionDetector.collision(
            lastShoulderVerPos, lastElbowVerPos, lastWristVerPos,
            lastShoulderVerPos, deg, lastWristVerPos)) {
      double pos = collisionDetector.verticalDistance(
              lastShoulderVerPos,
              deg,
              lastWristVerPos
      );
      if (ui != null) {
        ui.showError(String.format(
                SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
                pos
        ));
      }
      return false;
    }
    lastElbowVerPos = deg;
    sendToPort(Elbow.ACTION_EV + lastElbowVerPos);
    if (ui != null) {
      ui.setElbowVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public boolean moveWristVertically(int deg) {
    if (collisionDetector.collision(
            lastShoulderVerPos, lastElbowVerPos, lastWristVerPos,
            lastShoulderVerPos, lastElbowVerPos, deg)) {
      double pos = collisionDetector.verticalDistance(
              lastShoulderVerPos,
              lastElbowVerPos,
              deg
      );
      if (ui != null) {
        ui.showError(String.format(
                SixDOFArmResources.getString("ERROR_DANGEROUS_MOVE"),
                pos
        ));
      }
      return false;
    }
    lastWristVerPos = deg;
    sendToPort(Wrist.ACTION_WV + lastWristVerPos);
    if (ui != null) {
      ui.setWristVerticalPosition(deg);
    }
    return true;
  }

  @Override
  public void moveToOffPosition() {
    // Reserved for custom parking routine
  }

  @Override
  public void closeClamp() {
    sendToPort(Clamp.ACTION_CC);
    if (ui != null) {
      ui.setClampAperturelPosition(Clamp.MAX);
    }
  }

  @Override
  public void openClamp() {
    sendToPort(Clamp.ACTION_CO);
    if (ui != null) {
      ui.setClampAperturelPosition(Clamp.MIN);
    }
  }

  @Override
  public void setClamp(int degrees) {
    sendToPort(Clamp.ACTION_CS + degrees);
    if (ui != null) {
      ui.setClampAperturelPosition(degrees);
    }
  }

  @Override
  public void rotateWrist(int rotation) {
    sendToPort(Wrist.ACTION_WR + rotation);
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
    gameController.searchForControllers();
  }

  @Override
  public Set<String> getGameControllerNames() {
    return gameController.getControllerNames();
  }

  @Override
  public void enableGameControllers(boolean enable) {
    useGameControllers = enable;
  }

  @Override
  public boolean areGameControlelrsEnabled() {
    return useGameControllers;
  }

  @Override
  public void notifyUIReady() {
    ui.setSerialPortName(getSerialPortName());
    ui.setSerialDataRate(9600);
    ui.setSerialDataBit(8);
    ui.setSerialParity(SerialCommunicator.Parity.None);
    ui.setSerialStopBit(1);
    ui.setSerialTimeout(2000);

    ui.setTimeBetweenCommands(config.getTimeBetweenCommands());
    ui.setLogFilePathname(config.getLogFilePathname());
    ui.setClassifierFilename(config.getOpencvClassifierPathname());
    ui.setUseFaceRecognition(useFaceRecognition);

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
    if (useFaceRecognition) {
      if (!recognizer.isRunning()) {
        recognizer.startRecognition();
      }
    } else {
      recognizer.stopRecognition();
      if (ui != null) {
        ui.videoHasStopped();
      }
    }
  }

  @Override
  public void setClassifierFilePath(String absolutePath) {
    config.setOpencvClassifierPathname(absolutePath);
    recognizer.setClassifierName(absolutePath);
  }

  @Override
  public void shutdown() {
    useGameControllers = false;
    useFaceRecognition = false;
    gameController.shutdown();
    recognizer.stopRecognition();
    if (dispatcher != null) {
      dispatcher.shutdown();
    }
    if (comm.isConnected()) {
      comm.close();
    }
    logger.log(
            Level.INFO,
            SixDOFArmResources.getString("LOG_MESSAGE_PIERINHO_STOPPED")
    );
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
    if (isArmConnected()
            && useGameControllers
            && component != null
            && millis - prevMilliseconds > 50) {
      prevMilliseconds = millis;
      if (GameController.COMPONENT_SLIDER.equals(component)) {
        int clamp = Math.round(value * 70.0f) + 20;
        clamp = Math.max(Clamp.MIN, Math.min(Clamp.MAX, clamp));
        if (Math.abs(clamp - oldGameControllerClamp) > 2) {
          oldGameControllerClamp = clamp;
          setClamp(clamp);
        }
      } else if (GameController.COMPONENT_X_AXIS.equals(component)) {
        int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
        if (iValue >= -90 && iValue <= 90 && Math.abs(iValue - oldGameControllerX) > 5) {
          oldGameControllerX = iValue;
          moveShoulderHorizontally(-iValue);
        }
      } else if (GameController.COMPONENT_Y_AXIS.equals(component)) {
        int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
        if (iValue >= -90 && iValue <= 90 && Math.abs(iValue - oldGameControllerY) > 5) {
          oldGameControllerY = iValue;
          moveShoulderVertically(-iValue);
        }
      } else if (GameController.COMPONENT_Z_ROTATION.equals(component)) {
        int iValue = (int) ((value + 1.0f) * 90.0f) - 90;
        if (iValue >= -90 && iValue <= 90) {
          rotateWrist(iValue);
        }
      }
    }
  }

  @Override
  public void digitalActionPerformed(String component, boolean value) {
    if (isArmConnected() && useGameControllers && component != null && value) {
      if ("Button 0".equals(component)) {
        openClamp();
      } else if ("Button 1".equals(component)) {
        closeClamp();
      }
    }
  }

  @Override
  public void actionPerformed(
          Point point,
          Dimension dimension,
          BufferedImage image
  ) {
    if (ui != null && image != null) {
      ui.setVideoFrame(image);
    }
    if (!useFaceRecognition || !isArmConnected() || image == null
            || dimension == null || dimension.getWidth() <= 0 || dimension.getHeight() <= 0) {
      return;
    }

    int frameWidth = Math.max(1, image.getWidth());
    int frameHeight = Math.max(1, image.getHeight());
    double centerX = point.getX() + dimension.getWidth() / 2.0d;
    double centerY = point.getY() + dimension.getHeight() / 2.0d;

    int x = (int) Math.round(90.0d - (centerX * 180.0d / frameWidth));
    int y = (int) Math.round(90.0d - (centerY * 180.0d / frameHeight));

    if (x >= -90 && x <= 90 && Math.abs(x - lastFaceX) > 2) {
      lastFaceX = x;
      moveShoulderHorizontally(x);
    }
    if (y >= -90 && y <= 90 && Math.abs(y - lastFaceY) > 2) {
      lastFaceY = y;
      moveShoulderVertically(y);
    }
  }

  public static void main(String[] args) {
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
    }
  }

  private void syncCollisionDetectorGeometry() {
    if (collisionDetector != null && config != null) {
      collisionDetector.setBaseHeight(config.getBaseHeight());
      collisionDetector.setShoulderLength(config.getShoulderLength());
      collisionDetector.setElbowLength(config.getElbowLength());
      collisionDetector.setClampLength(config.getClampLength());
    }
  }

  private void loadConfiguration() {
    Path path = getConfigurationPath();
    if (!Files.exists(path)) {
      config = new SixDOFArmConfiguration();
      return;
    }

    Properties props = new Properties();
    try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
      props.load(reader);
      config = SixDOFArmConfiguration.fromProperties(props);
    } catch (IOException ex) {
      logger.log(Level.WARNING, "Unable to read configuration file " + path + ", using defaults", ex);
      config = new SixDOFArmConfiguration();
    }
  }

  @Override
  public void saveConfiguration() {
    Path path = getConfigurationPath();
    Properties props = config.toProperties();
    try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
      props.store(writer, "Pierin-oh! configuration");
      if (ui != null) {
        ui.showMessage("MSG_CONFIGURATION_SAVED");
      }
    } catch (IOException ex) {
      logger.log(Level.SEVERE, "Unable to save configuration file " + path, ex);
      if (ui != null) {
        ui.showError("Unable to save configuration: " + ex.getMessage());
      }
    }
  }

  private Path getConfigurationPath() {
    return Path.of(System.getProperty("user.home"), APPLICATION_NAME + ".conf.properties");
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

  /**
   * Executes a Pierin-oh! program on a background daemon thread so the UI
   * remains responsive.
   *
   * @param program Text of a Pierin-oh! program (lines separated by LF/CRLF).
   */
  @Override
  public void runProgram(String program) {
    if (!isArmConnected()) {
      if (ui != null) {
        ui.showError("ERROR_NOT_YET_CONNECTED");
      }
      return;
    }
    if (program == null) {
      return;
    }
    if (!programRunning.compareAndSet(false, true)) {
      return;
    }

    String pathname = (ui != null) ? ui.getProgramPathname() : null;
    final String displayPath = (pathname == null || pathname.isBlank())
            ? SixDOFArmResources.getString("COMMON_UNKNOWN")
            : pathname;

    Thread runner = new Thread(() -> {
      try {
        String[] lines = program.split("\\R");
        PierinhoLanguage lang = new PierinhoLanguage(this);

        logger.log(
                Level.INFO,
                SixDOFArmResources.getString("LOG_EXECUTING_PROGRAM"),
                displayPath
        );
        if (ui != null) {
          ui.notifyProgramMessage(Level.INFO, "LOG_EXECUTING_PROGRAM", displayPath);
        }

        boolean aborted = false;
        for (int i = 0; i < lines.length; i++) {
          if (!lines[i].isBlank() && !PierinhoLanguage.isComment(lines[i])) {
            if (!lang.executeCommand(lines[i], i)) {
              aborted = true;
              break;
            }
          }
        }

        if (aborted) {
          logger.log(
                  Level.SEVERE,
                  SixDOFArmResources.getString("LOG_ABORTED_PROGRAM"),
                  displayPath
          );
          if (ui != null) {
            ui.notifyProgramMessage(Level.SEVERE, "LOG_ABORTED_PROGRAM", displayPath);
          }
        } else {
          logger.log(
                  Level.INFO,
                  SixDOFArmResources.getString("LOG_FINISHED_EXECUTING_PROGRAM"),
                  displayPath
          );
          if (ui != null) {
            ui.notifyProgramMessage(Level.INFO, "LOG_FINISHED_EXECUTING_PROGRAM", displayPath);
          }
        }
      } finally {
        programRunning.set(false);
      }
    }, "Pierin-oh-ProgramRunner");
    runner.setDaemon(true);
    runner.start();
  }
}
