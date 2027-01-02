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

import it.gftblues.sixdofarm.joints.Joint;
import it.gftblues.sixdofarm.lang.Parser;
import it.gftblues.sixdofarm.lang.PihoException;
import it.gftblues.sixdofarm.lang.PihoInterpreter;
import it.gftblues.sixdofarm.lang.Stmt;
import it.gftblues.sixdofarm.lang.VirtualArmDriver;
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Facade for Pierin-oh! Script 2.0 ({@code .piho}) parsing, dry-run static &amp;
 * collision verification, and low-level joint command metadata.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class PierinhoLanguage {

  private static final Logger LOGGER = Logger.getLogger(PierinhoLanguage.class.getName());

  public static final String ACTION_SPEED = "SPEED";
  public static final String ACTION_RELAX = "RELAX";
  public static final int SPEED_MIN = 1;
  public static final int SPEED_MAX = 100;

  private static final Pattern SINGLE_CMD_PATTERN =
          Pattern.compile("^([A-Za-z]+)(?:\\s*(-?[0-9]+))?$");

  public static final int COMMAND_ACTION = 0;
  public static final int COMMAND_AMOUNT = 1;
  public static final int COMMAND_ERROR = 2;

  public static final String ERROR_NO_COMMAND_FOUND = "ERROR_NO_COMMAND_FOUND";
  public static final String ERROR_INVALID_COMMAND = "ERROR_INVALID_COMMAND";
  public static final String ERROR_UNEXPECTED_VALUE = "ERROR_UNEXPECTED_VALUE";
  public static final String ERROR_INVALID_VALUE_FOR_COMMAND = "ERROR_INVALID_VALUE_FOR_COMMAND";
  public static final String ERROR_POSSIBLE_COLLISION = "ERROR_POSSIBLE_COLLISION";

  private static final Map<String, PierinhoCommand> commands = populateCommands();

  private final SixDOFArmController armController;

  /**
   * Result of parsing and dry-run simulating a {@code .piho} 2.0 script.
   */
  public static final class VerificationResult {
    private final List<String> errors;
    private final List<Stmt> statements;
    private final int simulatedSteps;
    private final int simulatedMotions;
    private final ArmPose finalPose;

    public VerificationResult(
            List<String> errors,
            List<Stmt> statements,
            int simulatedSteps,
            int simulatedMotions,
            ArmPose finalPose
    ) {
      this.errors = Collections.unmodifiableList(errors);
      this.statements = Collections.unmodifiableList(statements);
      this.simulatedSteps = simulatedSteps;
      this.simulatedMotions = simulatedMotions;
      this.finalPose = finalPose;
    }

    public boolean isValid() {
      return errors.isEmpty();
    }

    public List<String> getErrors() {
      return errors;
    }

    public List<Stmt> getStatements() {
      return statements;
    }

    public int getSimulatedSteps() {
      return simulatedSteps;
    }

    public int getSimulatedMotions() {
      return simulatedMotions;
    }

    public ArmPose getFinalPose() {
      return finalPose;
    }
  }

  public PierinhoLanguage() {
    this.armController = null;
  }

  public PierinhoLanguage(SixDOFArmController armController) {
    this.armController = armController;
  }

  public void run(String pathname) {
    if (armController == null || pathname == null || pathname.isBlank()) {
      return;
    }
    try {
      String source = Files.readString(Path.of(pathname), StandardCharsets.UTF_8);
      armController.runProgram(source);
    } catch (IOException ex) {
      LOGGER.log(Level.SEVERE, "Unable to read Pierin-oh! program file: " + pathname, ex);
      armController.notifyError(
              String.format(armController.getExistingLabel("ERROR_FILE_DOES_NOT_EXIST"), pathname)
      );
    }
  }

  /**
   * Parses and dry-run simulates a {@code .piho} 2.0 script against a
   * {@link VirtualArmDriver} and {@link CollisionDetector} without moving
   * physical hardware.
   */
  public static VerificationResult verifyProgram(
          String program,
          ArmPose startPose,
          CollisionDetector detector
  ) {
    return verifyProgram(program, startPose, detector, new SensorRegistry());
  }

  public static VerificationResult verifyProgram(
          String program,
          ArmPose startPose,
          CollisionDetector detector,
          SensorRegistry liveSensors
  ) {
    ArmPose initialPose = startPose != null ? startPose : ArmPose.HOME;
    if (program == null || program.isBlank()) {
      return new VerificationResult(Collections.emptyList(), Collections.emptyList(), 0, 0, initialPose);
    }

    try {
      List<Stmt> ast = Parser.parse(program);
      VirtualArmDriver virtualArm = new VirtualArmDriver(initialPose, detector);
      SensorRegistry snapshot = liveSensors != null ? liveSensors.snapshot() : new SensorRegistry();
      PihoInterpreter interpreter = new PihoInterpreter(virtualArm, snapshot, true, () -> false, null);
      interpreter.execute(ast);
      return new VerificationResult(
              Collections.emptyList(),
              ast,
              interpreter.getStepCount(),
              virtualArm.getMotionCount(),
              virtualArm.getCurrentPose()
      );
    } catch (PihoException ex) {
      return new VerificationResult(
              Collections.singletonList(ex.getMessage()),
              Collections.emptyList(),
              0,
              0,
              initialPose
      );
    }
  }

  /**
   * Validates a low-level joint command string (used by {@code CommandDlg} and
   * direct serial terminal input).
   */
  public static String[] getValidCommand(String command) {
    String[] retval = new String[3];
    if (command == null) {
      retval[COMMAND_ACTION] = null;
      retval[COMMAND_AMOUNT] = null;
      retval[COMMAND_ERROR] = ERROR_NO_COMMAND_FOUND;
      return retval;
    }

    String trimmed = command.trim();
    Matcher matcher = SINGLE_CMD_PATTERN.matcher(trimmed);
    if (!matcher.matches()) {
      retval[COMMAND_ACTION] = trimmed.isEmpty() ? null : trimmed;
      retval[COMMAND_AMOUNT] = null;
      retval[COMMAND_ERROR] = ERROR_NO_COMMAND_FOUND;
      return retval;
    }

    String action = matcher.group(1).toUpperCase();
    String rawValue = matcher.group(2);
    retval[COMMAND_ACTION] = action;

    PierinhoCommand pc = commands.get(action);
    if (pc == null) {
      retval[COMMAND_AMOUNT] = null;
      retval[COMMAND_ERROR] = ERROR_NO_COMMAND_FOUND;
      return retval;
    }

    boolean foundVal = rawValue != null;
    int val = 0;
    if (foundVal) {
      try {
        val = Integer.parseInt(rawValue);
      } catch (NumberFormatException ex) {
        retval[COMMAND_AMOUNT] = rawValue;
        retval[COMMAND_ERROR] = ERROR_INVALID_VALUE_FOR_COMMAND;
        return retval;
      }
    }
    retval[COMMAND_AMOUNT] = Integer.toString(val);

    if (foundVal && !pc.hasParameter()) {
      retval[COMMAND_ERROR] = ERROR_UNEXPECTED_VALUE;
      return retval;
    }
    if (val < pc.getMin() || val > pc.getMax()) {
      retval[COMMAND_ERROR] = ERROR_INVALID_VALUE_FOR_COMMAND;
      return retval;
    }

    retval[COMMAND_ERROR] = null;
    return retval;
  }

  public static String[] getCommandList() {
    return commands.keySet().toArray(new String[0]);
  }

  private static Map<String, PierinhoCommand> populateCommands() {
    Map<String, PierinhoCommand> cmds = new HashMap<>();
    Map<String, Joint> joints = SixDOFArmController.getJoints();
    joints.forEach((key, value) -> cmds.putAll(value.getCommands()));
    return cmds;
  }

  public static PierinhoCommand getCommand(String action) {
    if (action == null) {
      return null;
    }
    return commands.get(action.toUpperCase());
  }

  public static boolean isComment(String line) {
    if (line == null) {
      return false;
    }
    return line.matches("^\\s*(#|//).*$");
  }
}
