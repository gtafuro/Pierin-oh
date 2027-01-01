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

import java.util.Properties;

/**
 * Data configuration for the robotic arm handling.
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
   * Default minimum time (ms) that has to pass between two commands.
   * 110ms is the registered minimum speed that allows fluid work.
   */
  public static final int DEFAULT_TIME_BETWEEN_COMMANDS = 600;

  private double gravity = EARTH_GRAVITY;
  private String opencvClassifierPathname = "lbpcascade_frontalface.xml";
  private double baseHeight = 0.135d;
  private double shoulderLength = 0.105d;
  private double elbowLength = 0.100d;
  private double clampLength = 0.155d;

  private double mathShoulderMass = 7.28d;
  private double mathShoulderLength = 0.35d;
  private double mathShoulderTorque = 25.0d;

  private double mathElbowMass = 3.83d;
  private double mathElbowLength = 0.25d;
  private double mathElbowTorque = 9.40d;

  private double mathWristMass = 7.98d;
  private double mathWristLength = 0.12d;
  private double mathWristTorque = 9.40d;

  private int timeBetweenCommands = DEFAULT_TIME_BETWEEN_COMMANDS;
  private String logFilePathname = null;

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

    baseHeight = rhs.baseHeight;
    shoulderLength = rhs.shoulderLength;
    elbowLength = rhs.elbowLength;
    clampLength = rhs.clampLength;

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
    logFilePathname = rhs.logFilePathname;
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
    props.setProperty("baseHeight", Double.toString(baseHeight));
    props.setProperty("shoulderLength", Double.toString(shoulderLength));
    props.setProperty("elbowLength", Double.toString(elbowLength));
    props.setProperty("clampLength", Double.toString(clampLength));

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
    if (logFilePathname != null) {
      props.setProperty("logFilePathname", logFilePathname);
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
    conf.setBaseHeight(parseDouble(props.getProperty("baseHeight"), conf.baseHeight));
    conf.setShoulderLength(parseDouble(props.getProperty("shoulderLength"), conf.shoulderLength));
    conf.setElbowLength(parseDouble(props.getProperty("elbowLength"), conf.elbowLength));
    conf.setClampLength(parseDouble(props.getProperty("clampLength"), conf.clampLength));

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
    String logPath = props.getProperty("logFilePathname");
    if (logPath != null && !logPath.isBlank()) {
      conf.setLogFilePathname(logPath);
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

  public String getLogFilePathname() {
    return logFilePathname;
  }

  public void setLogFilePathname(String pathname) {
    this.logFilePathname = pathname;
  }
}
