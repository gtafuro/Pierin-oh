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
import it.gftblues.sixdofarm.joints.Joint;
import it.gftblues.sixdofarm.joints.Shoulder;
import it.gftblues.sixdofarm.joints.Wrist;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Pierin-oh! language is a simple command language to provide sequential
 * movement instructions to the robotic arm.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class PierinhoLanguage {

  private static final Logger LOGGER = Logger.getLogger(PierinhoLanguage.class.getName());

  /**
   * Line feed.
   */
  private static final String LF = "\n";

  /**
   * Strict command syntax: action letters optionally followed by a signed integer.
   */
  private static final Pattern COMMAND_PATTERN = Pattern.compile("^([A-Za-z]+)(-?[0-9]+)?$");

  /**
   * Index of the action reported in the array returned by {@code getValidCommand()}.
   */
  public static final int COMMAND_ACTION = 0;

  /**
   * Index of the amount reported in the array returned by {@code getValidCommand()}.
   */
  public static final int COMMAND_AMOUNT = 1;

  /**
   * Index of the possible error reported in the array returned by {@code getValidCommand()}.
   */
  public static final int COMMAND_ERROR = 2;

  /**
   * Error key raised for a command not found.
   */
  public static final String ERROR_NO_COMMAND_FOUND = "ERROR_NO_COMMAND_FOUND";

  /**
   * Error key raised for an invalid command.
   */
  public static final String ERROR_INVALID_COMMAND = "ERROR_INVALID_COMMAND";

  /**
   * Error key raised for an unexpected parameter.
   */
  public static final String ERROR_UNEXPECTED_VALUE = "ERROR_UNEXPECTED_VALUE";

  /**
   * Error key raised for an invalid value for a given command.
   */
  public static final String ERROR_INVALID_VALUE_FOR_COMMAND =
          "ERROR_INVALID_VALUE_FOR_COMMAND";

  /**
   * Error key raised for a possible collision if the command is executed.
   */
  public static final String ERROR_POSSIBLE_COLLISION =
          "ERROR_POSSIBLE_COLLISION";

  /**
   * Map with all valid commands used by the Pierin-oh! language.
   */
  private static final Map<String, PierinhoCommand> commands = populateCommands();

  /**
   * A reference to the arm controller.
   */
  private final SixDOFArmController armController;

  /**
   * Default constructor (for validation/testing without a controller).
   */
  public PierinhoLanguage() {
    this.armController = null;
  }

  /**
   * Constructor.
   * @param armController The arm controller used for sending commands to the robotic arm.
   */
  public PierinhoLanguage(SixDOFArmController armController) {
    this.armController = armController;
  }

  /**
   * Reads and runs the program contained in the file {@code pathname}.
   * @param pathname The pathname of the program.
   */
  public void run(String pathname) {
    if (armController == null || pathname == null || pathname.isBlank()) {
      return;
    }
    Path path = Path.of(pathname);
    try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
      StringBuilder program = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) {
        program.append(line).append(LF);
      }
      armController.runProgram(program.toString());
    } catch (IOException ex) {
      LOGGER.log(Level.SEVERE, "Unable to read Pierin-oh! program file: " + pathname, ex);
      armController.notifyError(
              String.format(armController.getExistingLabel("ERROR_FILE_DOES_NOT_EXIST"), pathname)
      );
    }
  }

  /**
   * Executes a single command.
   * @param command The command to be executed.
   * @param line The 0-based line number of the program (used for error reporting).
   * @return {@code true} if the command is successfully executed, {@code false} otherwise.
   */
  public boolean executeCommand(String command, int line) {
    if (armController == null) {
      return false;
    }
    String[] cmd = getValidCommand(command);
    if (cmd[COMMAND_ERROR] != null) {
      String errorKey = cmd[COMMAND_ERROR];
      String message;
      if (ERROR_INVALID_VALUE_FOR_COMMAND.equals(errorKey)) {
        message = MessageFormat.format(
                armController.getExistingLabel(ERROR_INVALID_VALUE_FOR_COMMAND),
                cmd[COMMAND_AMOUNT],
                cmd[COMMAND_ACTION],
                line + 1
        );
      } else if (ERROR_UNEXPECTED_VALUE.equals(errorKey)) {
        message = MessageFormat.format(
                armController.getExistingLabel(ERROR_UNEXPECTED_VALUE),
                cmd[COMMAND_AMOUNT]
        );
      } else {
        message = MessageFormat.format(
                armController.getExistingLabel(ERROR_INVALID_COMMAND),
                command,
                line + 1
        );
      }
      armController.notifyError(message);
      return false;
    }

    String action = cmd[COMMAND_ACTION];
    int val = Integer.parseInt(cmd[COMMAND_AMOUNT]);
    boolean allowed = true;
    if (Shoulder.ACTION_SH.equals(action)) {
      armController.moveShoulderHorizontally(val);
    } else if (Shoulder.ACTION_SV.equals(action)) {
      allowed = armController.moveShoulderVertically(val);
    } else if (Elbow.ACTION_EV.equals(action)) {
      allowed = armController.moveElbowVertically(val);
    } else if (Wrist.ACTION_WR.equals(action)) {
      armController.rotateWrist(val);
    } else if (Wrist.ACTION_WV.equals(action)) {
      allowed = armController.moveWristVertically(val);
    } else if (Clamp.ACTION_CO.equals(action)) {
      armController.openClamp();
    } else if (Clamp.ACTION_CC.equals(action)) {
      armController.closeClamp();
    } else if (Clamp.ACTION_CS.equals(action)) {
      armController.setClamp(val);
    } else {
      armController.notifyError(
              MessageFormat.format(
                      armController.getExistingLabel(ERROR_INVALID_COMMAND),
                      command,
                      line + 1
              )
      );
      return false;
    }

    if (!allowed) {
      armController.notifyError(
              String.format(
                      armController.getExistingLabel(ERROR_POSSIBLE_COLLISION),
                      command,
                      line + 1
              )
      );
      return false;
    }
    return true;
  }

  /**
   * Parses and validates a Pierin-oh! command.
   * @param command The command string to be validated.
   * @return A 3-element {@code String} array:
   * <ul>
   *   <li>{@code COMMAND_ACTION}: the uppercase command action (or raw input on syntax failure)</li>
   *   <li>{@code COMMAND_AMOUNT}: the integer amount as string (defaults to {@code "0"} when omitted)</li>
   *   <li>{@code COMMAND_ERROR}: the error key, or {@code null} if valid</li>
   * </ul>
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
    Matcher matcher = COMMAND_PATTERN.matcher(trimmed);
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

  /**
   * Gets a {@code String} array with all valid commands.
   * @return The {@code String} array with all valid commands.
   */
  public static String[] getCommandList() {
    return commands.keySet().toArray(new String[0]);
  }

  /**
   * Creates all valid commands for the Pierin-oh! language.
   * @return {@code Map<String, PierinhoCommand>} with the commands.
   */
  private static Map<String, PierinhoCommand> populateCommands() {
    Map<String, PierinhoCommand> cmds = new HashMap<>();
    Map<String, Joint> joints = SixDOFArmController.getJoints();
    joints.forEach((key, value) -> cmds.putAll(value.getCommands()));
    return cmds;
  }

  /**
   * Gets the {@code PierinhoCommand} referred to the {@code action}.
   * @param action The action for which the command is required.
   * @return If found, the {@code PierinhoCommand}, {@code null} otherwise.
   */
  public static PierinhoCommand getCommand(String action) {
    if (action == null) {
      return null;
    }
    return commands.get(action.toUpperCase());
  }

  /**
   * Verifies if the {@code line} is a comment.
   * @param line The line to be tested.
   * @return {@code true} if a comment, {@code false} otherwise.
   */
  public static boolean isComment(String line) {
    if (line == null) {
      return false;
    }
    return line.matches("^\\s*#.*$");
  }
}
