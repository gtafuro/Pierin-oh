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

import it.gftblues.sixdofarm.joints.Clamp;
import it.gftblues.sixdofarm.joints.Elbow;
import it.gftblues.sixdofarm.joints.Shoulder;
import it.gftblues.sixdofarm.joints.Wrist;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Data configuration for the robotic arm handling, including geometry,
 * servo torque specs (in kg·cm), per-joint calibration, and last known pose.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class SixDOFArmConfiguration {
  /**
   * The value of Earth's gravity (m/s^2).
   */
  public static final double EARTH_GRAVITY = 9.807d;

  /**
   * Default minimum time (ms) between commands when ACK flow-control is inactive.
   */
  public static final int DEFAULT_TIME_BETWEEN_COMMANDS = 600;

  /**
   * Default ACK timeout in milliseconds for stop-and-wait flow control.
   */
  public static final int DEFAULT_ACK_TIMEOUT_MS = 3000;

  private double gravity = EARTH_GRAVITY;
  private String opencvClassifierPathname = "lbpcascade_frontalface.xml";
  private String videoSourceMode = "LOCAL_CAMERA";
  private int videoCameraIndex = 0;
  private String videoStreamUrl = "";
  private int videoBridgePort = 8765;

  private boolean gamepadInvertSH = false;
  private boolean gamepadInvertSV = false;
  private boolean gamepadInvertEV = false;
  private boolean gamepadInvertWR = false;
  private boolean gamepadInvertWV = false;
  private boolean gamepadInvertClamp = false;
  private double baseHeight = 0.135d;
  private double shoulderLength = 0.105d;
  private double elbowLength = 0.100d;
  private double clampLength = 0.155d;
  private double floorMargin = 0.005d;
  private double baseRadius = 0.035d;

  // Torque values are servo datasheet stall torques in kg·cm (25 kg·cm shoulder, 9.4 kg·cm MG996R).
  private double mathShoulderMass = 0.71d;
  private double mathShoulderLength = 0.35d;
  private double mathShoulderTorque = 25.0d;

  private double mathElbowMass = 0.38d;
  private double mathElbowLength = 0.25d;
  private double mathElbowTorque = 9.40d;

  private double mathWristMass = 0.78d;
  private double mathWristLength = 0.12d;
  private double mathWristTorque = 9.40d;

  private int timeBetweenCommands = DEFAULT_TIME_BETWEEN_COMMANDS;
  private int ackTimeoutMs = DEFAULT_ACK_TIMEOUT_MS;
  private String logFilePathname = null;

  private String serialPortName = "";
  private int serialDataRate = 115200;
  private int serialDataBits = 8;
  private String serialParity = "None";
  private int serialStopBits = 1;
  private int serialTimeout = 2000;
  private boolean simulationMode = false;
  private boolean gamepadEnabled = false;
  private int windowWidth = 980;
  private int windowHeight = 680;
  private int lastSelectedTab = 1;

  private String geminiCliPath = "";
  private String geminiModel = "";
  private String workspaceCalibration = "";

  private ArmPose lastKnownPose = ArmPose.PARK;
  private final Map<String, JointCalibration> calibrations = createDefaultCalibrations();

  private static Map<String, JointCalibration> createDefaultCalibrations() {
    Map<String, JointCalibration> map = new LinkedHashMap<>();
    map.put(Shoulder.ACTION_SH, new JointCalibration(true, 0, -90, 90));
    map.put(Shoulder.ACTION_SV, new JointCalibration(true, 0, -90, 90));
    map.put(Elbow.ACTION_EV, new JointCalibration(false, 0, -90, 90));
    map.put(Wrist.ACTION_WR, new JointCalibration(false, 0, -90, 90));
    map.put(Wrist.ACTION_WV, new JointCalibration(false, 0, -90, 90));
    map.put(Clamp.ACTION_CS, new JointCalibration(false, 0, Clamp.MIN, Clamp.MAX));
    return map;
  }

  /**
   * Default constructor.
   */
  public SixDOFArmConfiguration() {
  }

  /**
   * Copy constructor.
   * @param rhs The object to copy.
   */
  public SixDOFArmConfiguration(SixDOFArmConfiguration rhs) {
    gravity = rhs.gravity;
    opencvClassifierPathname = rhs.opencvClassifierPathname;
    videoSourceMode = rhs.videoSourceMode;
    videoCameraIndex = rhs.videoCameraIndex;
    videoStreamUrl = rhs.videoStreamUrl;
    videoBridgePort = rhs.videoBridgePort;

    gamepadInvertSH = rhs.gamepadInvertSH;
    gamepadInvertSV = rhs.gamepadInvertSV;
    gamepadInvertEV = rhs.gamepadInvertEV;
    gamepadInvertWR = rhs.gamepadInvertWR;
    gamepadInvertWV = rhs.gamepadInvertWV;
    gamepadInvertClamp = rhs.gamepadInvertClamp;

    baseHeight = rhs.baseHeight;
    shoulderLength = rhs.shoulderLength;
    elbowLength = rhs.elbowLength;
    clampLength = rhs.clampLength;
    floorMargin = rhs.floorMargin;
    baseRadius = rhs.baseRadius;

    mathShoulderMass = rhs.mathShoulderMass;
    mathShoulderLength = rhs.mathShoulderLength;
    mathShoulderTorque = rhs.mathShoulderTorque;

    mathElbowMass = rhs.mathElbowMass;
    mathElbowLength = rhs.mathElbowLength;
    mathElbowTorque = rhs.mathElbowTorque;

    mathWristMass = rhs.mathWristMass;
    mathWristLength = rhs.mathWristLength;
    mathWristTorque = rhs.mathWristTorque;

    timeBetweenCommands = rhs.timeBetweenCommands;
    ackTimeoutMs = rhs.ackTimeoutMs;
    logFilePathname = rhs.logFilePathname;

    serialPortName = rhs.serialPortName;
    serialDataRate = rhs.serialDataRate;
    serialDataBits = rhs.serialDataBits;
    serialParity = rhs.serialParity;
    serialStopBits = rhs.serialStopBits;
    serialTimeout = rhs.serialTimeout;
    simulationMode = rhs.simulationMode;
    gamepadEnabled = rhs.gamepadEnabled;
    windowWidth = rhs.windowWidth;
    windowHeight = rhs.windowHeight;
    lastSelectedTab = rhs.lastSelectedTab;

    geminiCliPath = rhs.geminiCliPath;
    geminiModel = rhs.geminiModel;
    workspaceCalibration = rhs.workspaceCalibration;

    lastKnownPose = rhs.lastKnownPose;

    calibrations.clear();
    calibrations.putAll(rhs.calibrations);
  }

  /**
   * Serializes this configuration into a {@link Properties} instance.
   * @return A {@code Properties} object representing this configuration.
   */
  public Properties toProperties() {
    Properties props = new Properties();
    props.setProperty("gravity", Double.toString(gravity));
    if (opencvClassifierPathname != null) {
      props.setProperty("opencvClassifierPathname", opencvClassifierPathname);
    }
    if (videoSourceMode != null) {
      props.setProperty("videoSourceMode", videoSourceMode);
    }
    props.setProperty("videoCameraIndex", Integer.toString(videoCameraIndex));
    if (videoStreamUrl != null) {
      props.setProperty("videoStreamUrl", videoStreamUrl);
    }
    props.setProperty("videoBridgePort", Integer.toString(videoBridgePort));

    props.setProperty("gamepad.invert.SH", Boolean.toString(gamepadInvertSH));
    props.setProperty("gamepad.invert.SV", Boolean.toString(gamepadInvertSV));
    props.setProperty("gamepad.invert.EV", Boolean.toString(gamepadInvertEV));
    props.setProperty("gamepad.invert.WR", Boolean.toString(gamepadInvertWR));
    props.setProperty("gamepad.invert.WV", Boolean.toString(gamepadInvertWV));
    props.setProperty("gamepad.invert.CS", Boolean.toString(gamepadInvertClamp));
    props.setProperty("baseHeight", Double.toString(baseHeight));
    props.setProperty("shoulderLength", Double.toString(shoulderLength));
    props.setProperty("elbowLength", Double.toString(elbowLength));
    props.setProperty("clampLength", Double.toString(clampLength));
    props.setProperty("floorMargin", Double.toString(floorMargin));
    props.setProperty("baseRadius", Double.toString(baseRadius));

    props.setProperty("mathShoulderMass", Double.toString(mathShoulderMass));
    props.setProperty("mathShoulderLength", Double.toString(mathShoulderLength));
    props.setProperty("mathShoulderTorque", Double.toString(mathShoulderTorque));

    props.setProperty("mathElbowMass", Double.toString(mathElbowMass));
    props.setProperty("mathElbowLength", Double.toString(mathElbowLength));
    props.setProperty("mathElbowTorque", Double.toString(mathElbowTorque));

    props.setProperty("mathWristMass", Double.toString(mathWristMass));
    props.setProperty("mathWristLength", Double.toString(mathWristLength));
    props.setProperty("mathWristTorque", Double.toString(mathWristTorque));

    props.setProperty("timeBetweenCommands", Integer.toString(timeBetweenCommands));
    props.setProperty("ackTimeoutMs", Integer.toString(ackTimeoutMs));
    if (logFilePathname != null) {
      props.setProperty("logFilePathname", logFilePathname);
    }

    if (serialPortName != null) {
      props.setProperty("serial.portName", serialPortName);
    }
    props.setProperty("serial.dataRate", Integer.toString(serialDataRate));
    props.setProperty("serial.dataBits", Integer.toString(serialDataBits));
    if (serialParity != null) {
      props.setProperty("serial.parity", serialParity);
    }
    props.setProperty("serial.stopBits", Integer.toString(serialStopBits));
    props.setProperty("serial.timeout", Integer.toString(serialTimeout));
    props.setProperty("simulationMode", Boolean.toString(simulationMode));
    props.setProperty("gamepad.enabled", Boolean.toString(gamepadEnabled));
    props.setProperty("ui.windowWidth", Integer.toString(windowWidth));
    props.setProperty("ui.windowHeight", Integer.toString(windowHeight));
    props.setProperty("ui.lastSelectedTab", Integer.toString(lastSelectedTab));
    if (geminiCliPath != null) {
      props.setProperty("ai.geminiCliPath", geminiCliPath);
    }
    if (geminiModel != null) {
      props.setProperty("ai.geminiModel", geminiModel);
    }
    if (workspaceCalibration != null) {
      props.setProperty("vision.workspaceCalibration", workspaceCalibration);
    }

    if (lastKnownPose != null) {
      props.setProperty("lastPose.SH", Integer.toString(lastKnownPose.getShoulderHorizontal()));
      props.setProperty("lastPose.SV", Integer.toString(lastKnownPose.getShoulderVertical()));
      props.setProperty("lastPose.EV", Integer.toString(lastKnownPose.getElbowVertical()));
      props.setProperty("lastPose.WR", Integer.toString(lastKnownPose.getWristRotation()));
      props.setProperty("lastPose.WV", Integer.toString(lastKnownPose.getWristVertical()));
      props.setProperty("lastPose.CS", Integer.toString(lastKnownPose.getClamp()));
    }

    for (Map.Entry<String, JointCalibration> entry : calibrations.entrySet()) {
      String prefix = "calibration." + entry.getKey() + ".";
      JointCalibration cal = entry.getValue();
      props.setProperty(prefix + "inverted", Boolean.toString(cal.isInverted()));
      props.setProperty(prefix + "offsetDeg", Integer.toString(cal.getOffsetDeg()));
      props.setProperty(prefix + "minDeg", Integer.toString(cal.getMinDeg()));
      props.setProperty(prefix + "maxDeg", Integer.toString(cal.getMaxDeg()));
    }

    return props;
  }

  /**
   * Creates a {@code SixDOFArmConfiguration} from a {@link Properties} instance,
   * falling back to defaults for any missing or malformed keys.
   * @param props The source properties.
   * @return A populated configuration object.
   */
  public static SixDOFArmConfiguration fromProperties(Properties props) {
    SixDOFArmConfiguration conf = new SixDOFArmConfiguration();
    if (props == null) {
      return conf;
    }
    conf.setGravity(parseDouble(props.getProperty("gravity"), conf.gravity));
    String classifier = props.getProperty("opencvClassifierPathname");
    if (classifier != null && !classifier.isBlank()) {
      conf.setOpencvClassifierPathname(classifier);
    }
    String srcMode = props.getProperty("videoSourceMode");
    if (srcMode != null && !srcMode.isBlank()) {
      conf.setVideoSourceMode(srcMode);
    }
    conf.setVideoCameraIndex(parseInt(props.getProperty("videoCameraIndex"), conf.videoCameraIndex));
    String streamUrl = props.getProperty("videoStreamUrl");
    if (streamUrl != null) {
      conf.setVideoStreamUrl(streamUrl);
    }
    conf.setVideoBridgePort(parseInt(props.getProperty("videoBridgePort"), conf.videoBridgePort));

    conf.setGamepadInvertSH(parseBoolean(props.getProperty("gamepad.invert.SH"), conf.gamepadInvertSH));
    conf.setGamepadInvertSV(parseBoolean(props.getProperty("gamepad.invert.SV"), conf.gamepadInvertSV));
    conf.setGamepadInvertEV(parseBoolean(props.getProperty("gamepad.invert.EV"), conf.gamepadInvertEV));
    conf.setGamepadInvertWR(parseBoolean(props.getProperty("gamepad.invert.WR"), conf.gamepadInvertWR));
    conf.setGamepadInvertWV(parseBoolean(props.getProperty("gamepad.invert.WV"), conf.gamepadInvertWV));
    conf.setGamepadInvertClamp(parseBoolean(props.getProperty("gamepad.invert.CS"), conf.gamepadInvertClamp));
    conf.setBaseHeight(parseDouble(props.getProperty("baseHeight"), conf.baseHeight));
    conf.setShoulderLength(parseDouble(props.getProperty("shoulderLength"), conf.shoulderLength));
    conf.setElbowLength(parseDouble(props.getProperty("elbowLength"), conf.elbowLength));
    conf.setClampLength(parseDouble(props.getProperty("clampLength"), conf.clampLength));
    conf.setFloorMargin(parseDouble(props.getProperty("floorMargin"), conf.floorMargin));
    conf.setBaseRadius(parseDouble(props.getProperty("baseRadius"), conf.baseRadius));

    conf.setMathShoulderMass(parseDouble(props.getProperty("mathShoulderMass"), conf.mathShoulderMass));
    conf.setMathShoulderLength(parseDouble(props.getProperty("mathShoulderLength"), conf.mathShoulderLength));
    conf.setMathShoulderTorque(parseDouble(props.getProperty("mathShoulderTorque"), conf.mathShoulderTorque));

    conf.setMathElbowMass(parseDouble(props.getProperty("mathElbowMass"), conf.mathElbowMass));
    conf.setMathElbowLength(parseDouble(props.getProperty("mathElbowLength"), conf.mathElbowLength));
    conf.setMathElbowTorque(parseDouble(props.getProperty("mathElbowTorque"), conf.mathElbowTorque));

    conf.setMathWristMass(parseDouble(props.getProperty("mathWristMass"), conf.mathWristMass));
    conf.setMathWristLength(parseDouble(props.getProperty("mathWristLength"), conf.mathWristLength));
    conf.setMathWristTorque(parseDouble(props.getProperty("mathWristTorque"), conf.mathWristTorque));

    conf.setTimeBetweenCommands(parseInt(props.getProperty("timeBetweenCommands"), conf.timeBetweenCommands));
    conf.setAckTimeoutMs(parseInt(props.getProperty("ackTimeoutMs"), conf.ackTimeoutMs));
    String logPath = props.getProperty("logFilePathname");
    if (logPath != null && !logPath.isBlank()) {
      conf.setLogFilePathname(logPath);
    }

    String portName = props.getProperty("serial.portName");
    if (portName != null) {
      conf.setSerialPortName(portName);
    }
    conf.setSerialDataRate(parseInt(props.getProperty("serial.dataRate"), conf.serialDataRate));
    conf.setSerialDataBits(parseInt(props.getProperty("serial.dataBits"), conf.serialDataBits));
    String parity = props.getProperty("serial.parity");
    if (parity != null && !parity.isBlank()) {
      conf.setSerialParity(parity);
    }
    conf.setSerialStopBits(parseInt(props.getProperty("serial.stopBits"), conf.serialStopBits));
    conf.setSerialTimeout(parseInt(props.getProperty("serial.timeout"), conf.serialTimeout));
    conf.setSimulationMode(parseBoolean(props.getProperty("simulationMode"), conf.simulationMode));
    conf.setGamepadEnabled(parseBoolean(props.getProperty("gamepad.enabled"), conf.gamepadEnabled));
    conf.setWindowWidth(parseInt(props.getProperty("ui.windowWidth"), conf.windowWidth));
    conf.setWindowHeight(parseInt(props.getProperty("ui.windowHeight"), conf.windowHeight));
    conf.setLastSelectedTab(parseInt(props.getProperty("ui.lastSelectedTab"), conf.lastSelectedTab));
    String cliPath = props.getProperty("ai.geminiCliPath");
    if (cliPath != null) {
      conf.setGeminiCliPath(cliPath);
    }
    String model = props.getProperty("ai.geminiModel");
    if (model != null) {
      conf.setGeminiModel(model);
    }
    String cal = props.getProperty("vision.workspaceCalibration");
    if (cal != null) {
      conf.setWorkspaceCalibration(cal);
    }

    ArmPose defPose = conf.getLastKnownPose();
    conf.setLastKnownPose(new ArmPose(
            parseInt(props.getProperty("lastPose.SH"), defPose.getShoulderHorizontal()),
            parseInt(props.getProperty("lastPose.SV"), defPose.getShoulderVertical()),
            parseInt(props.getProperty("lastPose.EV"), defPose.getElbowVertical()),
            parseInt(props.getProperty("lastPose.WR"), defPose.getWristRotation()),
            parseInt(props.getProperty("lastPose.WV"), defPose.getWristVertical()),
            parseInt(props.getProperty("lastPose.CS"), defPose.getClamp())
    ));

    for (String axis : conf.calibrations.keySet()) {
      JointCalibration defCal = conf.calibrations.get(axis);
      String prefix = "calibration." + axis + ".";
      boolean inverted = parseBoolean(props.getProperty(prefix + "inverted"), defCal.isInverted());
      int offset = parseInt(props.getProperty(prefix + "offsetDeg"), defCal.getOffsetDeg());
      int min = parseInt(props.getProperty(prefix + "minDeg"), defCal.getMinDeg());
      int max = parseInt(props.getProperty(prefix + "maxDeg"), defCal.getMaxDeg());
      if (min <= max) {
        conf.setCalibration(axis, new JointCalibration(inverted, offset, min, max));
      }
    }

    return conf;
  }

  private static double parseDouble(String raw, double fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return Double.parseDouble(raw.trim());
    } catch (NumberFormatException ex) {
      return fallback;
    }
  }

  private static int parseInt(String raw, int fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException ex) {
      return fallback;
    }
  }

  private static boolean parseBoolean(String raw, boolean fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    return Boolean.parseBoolean(raw.trim());
  }

  public double getGravity() {
    return gravity;
  }

  public void setGravity(double gravity) {
    this.gravity = gravity;
  }

  public String getOpencvClassifierPathname() {
    return opencvClassifierPathname;
  }

  public void setOpencvClassifierPathname(String opencvClassifierPathname) {
    this.opencvClassifierPathname = opencvClassifierPathname;
  }

  public String getVideoSourceMode() {
    return videoSourceMode;
  }

  public void setVideoSourceMode(String videoSourceMode) {
    if (videoSourceMode != null && !videoSourceMode.isBlank()) {
      this.videoSourceMode = videoSourceMode.trim();
    }
  }

  public int getVideoCameraIndex() {
    return videoCameraIndex;
  }

  public void setVideoCameraIndex(int videoCameraIndex) {
    this.videoCameraIndex = Math.max(0, videoCameraIndex);
  }

  public String getVideoStreamUrl() {
    return videoStreamUrl;
  }

  public void setVideoStreamUrl(String videoStreamUrl) {
    this.videoStreamUrl = videoStreamUrl != null ? videoStreamUrl.trim() : "";
  }

  public int getVideoBridgePort() {
    return videoBridgePort;
  }

  public void setVideoBridgePort(int videoBridgePort) {
    if (videoBridgePort > 0 && videoBridgePort <= 65535) {
      this.videoBridgePort = videoBridgePort;
    }
  }

  public boolean isGamepadInvertSH() {
    return gamepadInvertSH;
  }

  public void setGamepadInvertSH(boolean gamepadInvertSH) {
    this.gamepadInvertSH = gamepadInvertSH;
  }

  public boolean isGamepadInvertSV() {
    return gamepadInvertSV;
  }

  public void setGamepadInvertSV(boolean gamepadInvertSV) {
    this.gamepadInvertSV = gamepadInvertSV;
  }

  public boolean isGamepadInvertEV() {
    return gamepadInvertEV;
  }

  public void setGamepadInvertEV(boolean gamepadInvertEV) {
    this.gamepadInvertEV = gamepadInvertEV;
  }

  public boolean isGamepadInvertWR() {
    return gamepadInvertWR;
  }

  public void setGamepadInvertWR(boolean gamepadInvertWR) {
    this.gamepadInvertWR = gamepadInvertWR;
  }

  public boolean isGamepadInvertWV() {
    return gamepadInvertWV;
  }

  public void setGamepadInvertWV(boolean gamepadInvertWV) {
    this.gamepadInvertWV = gamepadInvertWV;
  }

  public boolean isGamepadInvertClamp() {
    return gamepadInvertClamp;
  }

  public void setGamepadInvertClamp(boolean gamepadInvertClamp) {
    this.gamepadInvertClamp = gamepadInvertClamp;
  }

  public double getBaseHeight() {
    return baseHeight;
  }

  public void setBaseHeight(double height) {
    this.baseHeight = height;
  }

  public double getShoulderLength() {
    return shoulderLength;
  }

  public void setShoulderLength(double length) {
    this.shoulderLength = length;
  }

  public double getElbowLength() {
    return elbowLength;
  }

  public void setElbowLength(double length) {
    this.elbowLength = length;
  }

  public double getClampLength() {
    return clampLength;
  }

  public void setClampLength(double length) {
    this.clampLength = length;
  }

  public double getFloorMargin() {
    return floorMargin;
  }

  public void setFloorMargin(double floorMargin) {
    this.floorMargin = Math.max(0.0d, floorMargin);
  }

  public double getBaseRadius() {
    return baseRadius;
  }

  public void setBaseRadius(double baseRadius) {
    this.baseRadius = Math.max(0.0d, baseRadius);
  }

  public double getMathShoulderMass() {
    return mathShoulderMass;
  }

  public void setMathShoulderMass(double mass) {
    this.mathShoulderMass = mass;
  }

  public double getMathShoulderLength() {
    return mathShoulderLength;
  }

  public void setMathShoulderLength(double length) {
    this.mathShoulderLength = length;
  }

  public double getMathShoulderTorque() {
    return mathShoulderTorque;
  }

  public void setMathShoulderTorque(double torque) {
    this.mathShoulderTorque = torque;
  }

  public double getMathElbowMass() {
    return mathElbowMass;
  }

  public void setMathElbowMass(double mass) {
    this.mathElbowMass = mass;
  }

  public double getMathElbowLength() {
    return mathElbowLength;
  }

  public void setMathElbowLength(double length) {
    this.mathElbowLength = length;
  }

  public double getMathElbowTorque() {
    return mathElbowTorque;
  }

  public void setMathElbowTorque(double torque) {
    this.mathElbowTorque = torque;
  }

  public double getMathWristMass() {
    return mathWristMass;
  }

  public void setMathWristMass(double mass) {
    this.mathWristMass = mass;
  }

  public double getMathWristLength() {
    return mathWristLength;
  }

  public void setMathWristLength(double length) {
    this.mathWristLength = length;
  }

  public double getMathWristTorque() {
    return mathWristTorque;
  }

  public void setMathWristTorque(double torque) {
    this.mathWristTorque = torque;
  }

  public int getTimeBetweenCommands() {
    return timeBetweenCommands;
  }

  public void setTimeBetweenCommands(int timeBetweenCommands) {
    this.timeBetweenCommands = Math.max(0, timeBetweenCommands);
  }

  public int getAckTimeoutMs() {
    return ackTimeoutMs;
  }

  public void setAckTimeoutMs(int ackTimeoutMs) {
    this.ackTimeoutMs = Math.max(100, ackTimeoutMs);
  }

  public String getLogFilePathname() {
    return logFilePathname;
  }

  public void setLogFilePathname(String pathname) {
    this.logFilePathname = pathname;
  }

  public String getSerialPortName() {
    return serialPortName;
  }

  public void setSerialPortName(String serialPortName) {
    this.serialPortName = serialPortName != null ? serialPortName.trim() : "";
  }

  public int getSerialDataRate() {
    return serialDataRate;
  }

  public void setSerialDataRate(int serialDataRate) {
    if (serialDataRate > 0) {
      this.serialDataRate = serialDataRate;
    }
  }

  public int getSerialDataBits() {
    return serialDataBits;
  }

  public void setSerialDataBits(int serialDataBits) {
    if (serialDataBits >= 5 && serialDataBits <= 8) {
      this.serialDataBits = serialDataBits;
    }
  }

  public String getSerialParity() {
    return serialParity;
  }

  public void setSerialParity(String serialParity) {
    if (serialParity != null && !serialParity.isBlank()) {
      this.serialParity = serialParity.trim();
    }
  }

  public int getSerialStopBits() {
    return serialStopBits;
  }

  public void setSerialStopBits(int serialStopBits) {
    if (serialStopBits == 1 || serialStopBits == 2) {
      this.serialStopBits = serialStopBits;
    }
  }

  public int getSerialTimeout() {
    return serialTimeout;
  }

  public void setSerialTimeout(int serialTimeout) {
    if (serialTimeout >= 100) {
      this.serialTimeout = serialTimeout;
    }
  }

  public boolean isSimulationMode() {
    return simulationMode;
  }

  public void setSimulationMode(boolean simulationMode) {
    this.simulationMode = simulationMode;
  }

  public boolean isGamepadEnabled() {
    return gamepadEnabled;
  }

  public void setGamepadEnabled(boolean gamepadEnabled) {
    this.gamepadEnabled = gamepadEnabled;
  }

  public int getWindowWidth() {
    return windowWidth;
  }

  public void setWindowWidth(int windowWidth) {
    if (windowWidth >= 700) {
      this.windowWidth = windowWidth;
    }
  }

  public int getWindowHeight() {
    return windowHeight;
  }

  public void setWindowHeight(int windowHeight) {
    if (windowHeight >= 540) {
      this.windowHeight = windowHeight;
    }
  }

  public int getLastSelectedTab() {
    return lastSelectedTab;
  }

  public void setLastSelectedTab(int lastSelectedTab) {
    if (lastSelectedTab >= 0) {
      this.lastSelectedTab = lastSelectedTab;
    }
  }

  public String getGeminiCliPath() {
    return geminiCliPath;
  }

  public void setGeminiCliPath(String geminiCliPath) {
    this.geminiCliPath = geminiCliPath != null ? geminiCliPath.trim() : "";
  }

  public String getGeminiModel() {
    return geminiModel;
  }

  public void setGeminiModel(String geminiModel) {
    this.geminiModel = geminiModel != null ? geminiModel.trim() : "";
  }

  public String getWorkspaceCalibration() {
    return workspaceCalibration;
  }

  public void setWorkspaceCalibration(String workspaceCalibration) {
    this.workspaceCalibration = workspaceCalibration != null ? workspaceCalibration.trim() : "";
  }

  public ArmPose getLastKnownPose() {
    return lastKnownPose;
  }

  public void setLastKnownPose(ArmPose lastKnownPose) {
    if (lastKnownPose != null) {
      this.lastKnownPose = lastKnownPose;
    }
  }

  public JointCalibration getCalibration(String action) {
    return calibrations.getOrDefault(action, new JointCalibration(false, 0, -90, 90));
  }

  public void setCalibration(String action, JointCalibration calibration) {
    if (action != null && calibration != null) {
      calibrations.put(action, calibration);
    }
  }

  public Map<String, JointCalibration> getCalibrations() {
    return Collections.unmodifiableMap(calibrations);
  }
}
