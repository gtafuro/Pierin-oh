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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser, static verifier (with collision dry-run), and command dispatcher for
 * the Pierin-oh! ({@code .piho}) scripting language.
 *
 * <p>Supported instructions:</p>
 * <ul>
 *   <li>Joint moves: {@code SH}, {@code SV}, {@code EV}, {@code WR}, {@code WV},
 *       {@code CO}, {@code CC}, {@code CS}</li>
 *   <li>Coordinated multi-joint move: {@code MOVE sh,sv,ev,wr,wv,cs}</li>
 *   <li>Named poses: {@code POSE HOME}, {@code POSE PARK}</li>
 *   <li>Timing &amp; speed: {@code WAIT <ms>} (0..60000), {@code SPEED <1..100>}</li>
 *   <li>Loops: {@code REPEAT <1..1000>} ... {@code END}</li>
 * </ul>
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class PierinhoLanguage {

  private static final Logger LOGGER = Logger.getLogger(PierinhoLanguage.class.getName());

  private static final String LF = "\n";
  private static final int MAX_EXPANDED_INSTRUCTIONS = 10_000;

  public static final String ACTION_WAIT = "WAIT";
  public static final String ACTION_SPEED = "SPEED";
  public static final String ACTION_POSE = "POSE";
  public static final String ACTION_MOVE = "MOVE";
  public static final String ACTION_REPEAT = "REPEAT";
  public static final String ACTION_END = "END";
  public static final String ACTION_RELAX = "RELAX";

  public static final int WAIT_MIN_MS = 0;
  public static final int WAIT_MAX_MS = 60_000;
  public static final int SPEED_MIN = 1;
  public static final int SPEED_MAX = 100;
  public static final int REPEAT_MIN = 1;
  public static final int REPEAT_MAX = 1000;

  private static final Pattern SINGLE_CMD_PATTERN =
          Pattern.compile("^([A-Za-z]+)(?:\\s*(-?[0-9]+))?$");
  private static final Pattern POSE_PATTERN =
          Pattern.compile("^POSE\\s+([A-Za-z]+)$", Pattern.CASE_INSENSITIVE);
  private static final Pattern MOVE_PATTERN =
          Pattern.compile("^MOVE\\s+(-?[0-9]+)\\s*,\\s*(-?[0-9]+)\\s*,\\s*(-?[0-9]+)\\s*,\\s*(-?[0-9]+)\\s*,\\s*(-?[0-9]+)\\s*,\\s*(-?[0-9]+)$",
                  Pattern.CASE_INSENSITIVE);
  private static final Pattern REPEAT_PATTERN =
          Pattern.compile("^REPEAT\\s+([0-9]+)$", Pattern.CASE_INSENSITIVE);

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
   * One expanded, validated instruction ready for execution.
   */
  public static final class Instruction {
    private final int sourceLine;
    private final String rawText;
    private final String action;
    private final int value;
    private final ArmPose targetPose;

    public Instruction(int sourceLine, String rawText, String action, int value, ArmPose targetPose) {
      this.sourceLine = sourceLine;
      this.rawText = rawText;
      this.action = action;
      this.value = value;
      this.targetPose = targetPose;
    }

    public int getSourceLine() {
      return sourceLine;
    }

    public String getRawText() {
      return rawText;
    }

    public String getAction() {
      return action;
    }

    public int getValue() {
      return value;
    }

    public ArmPose getTargetPose() {
      return targetPose;
    }
  }

  /**
   * Result of static verification + collision dry-run of a {@code .piho} program.
   */
  public static final class VerificationResult {
    private final List<String> errors;
    private final List<Instruction> instructions;
    private final ArmPose finalPose;

    public VerificationResult(List<String> errors, List<Instruction> instructions, ArmPose finalPose) {
      this.errors = Collections.unmodifiableList(errors);
      this.instructions = Collections.unmodifiableList(instructions);
      this.finalPose = finalPose;
    }

    public boolean isValid() {
      return errors.isEmpty();
    }

    public List<String> getErrors() {
      return errors;
    }

    public List<Instruction> getInstructions() {
      return instructions;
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
   * Validates syntax, loop balance, parameter ranges, and simulates every move
   * against {@link CollisionDetector} without touching the physical hardware.
   *
   * @param program Full program source text.
   * @param startPose Starting arm pose for dry-run collision checking.
   * @param detector Collision detector configured with the arm's geometry.
   * @return Verification result with any errors and expanded instructions.
   */
  public static VerificationResult verifyProgram(
          String program,
          ArmPose startPose,
          CollisionDetector detector
  ) {
    List<String> errors = new ArrayList<>();
    List<Instruction> expanded = new ArrayList<>();
    ArmPose simulatedPose = startPose != null ? startPose : ArmPose.HOME;

    if (program == null || program.isBlank()) {
      return new VerificationResult(errors, expanded, simulatedPose);
    }

    String[] rawLines = program.split("\\R");
    List<String> trimmedLines = new ArrayList<>(rawLines.length);
    for (String l : rawLines) {
      trimmedLines.add(l.trim());
    }

    // First pass: validate REPEAT / END structure and match loop boundaries
    Map<Integer, Integer> repeatToEnd = new HashMap<>();
    Deque<Integer> openLoops = new ArrayDeque<>();
    for (int i = 0; i < trimmedLines.size(); i++) {
      String line = trimmedLines.get(i);
      if (line.isEmpty() || isComment(line)) {
        continue;
      }
      String upper = line.toUpperCase();
      if (upper.startsWith(ACTION_REPEAT)) {
        Matcher rm = REPEAT_PATTERN.matcher(line);
        if (!rm.matches()) {
          errors.add("Line " + (i + 1) + ": invalid REPEAT syntax '" + line + "'.");
          continue;
        }
        try {
          int count = Integer.parseInt(rm.group(1));
          if (count < REPEAT_MIN || count > REPEAT_MAX) {
            errors.add("Line " + (i + 1) + ": REPEAT count out of range (" + REPEAT_MIN + ".." + REPEAT_MAX + ").");
            continue;
          }
        } catch (NumberFormatException ex) {
          errors.add("Line " + (i + 1) + ": invalid REPEAT count.");
          continue;
        }
        openLoops.push(i);
      } else if (ACTION_END.equals(upper)) {
        if (openLoops.isEmpty()) {
          errors.add("Line " + (i + 1) + ": unexpected END without matching REPEAT.");
        } else {
          int startIdx = openLoops.pop();
          repeatToEnd.put(startIdx, i);
        }
      }
    }
    while (!openLoops.isEmpty()) {
      int unclosed = openLoops.pop();
      errors.add("Line " + (unclosed + 1) + ": unclosed REPEAT block (missing END).");
    }
    if (!errors.isEmpty()) {
      return new VerificationResult(errors, expanded, simulatedPose);
    }

    // Second pass: recursively expand loops, validate each command, and dry-run collisions
    ArmPose[] poseHolder = new ArmPose[]{simulatedPose};
    expandRange(trimmedLines, 0, trimmedLines.size(), repeatToEnd, detector, poseHolder, expanded, errors);
    return new VerificationResult(errors, expanded, poseHolder[0]);
  }

  private static void expandRange(
          List<String> lines,
          int fromIdx,
          int toIdx,
          Map<Integer, Integer> repeatToEnd,
          CollisionDetector detector,
          ArmPose[] poseHolder,
          List<Instruction> out,
          List<String> errors
  ) {
    int i = fromIdx;
    while (i < toIdx) {
      String line = lines.get(i);
      if (line.isEmpty() || isComment(line)) {
        i++;
        continue;
      }
      if (out.size() >= MAX_EXPANDED_INSTRUCTIONS) {
        errors.add("Line " + (i + 1) + ": program exceeds maximum expanded instruction limit (" + MAX_EXPANDED_INSTRUCTIONS + ").");
        return;
      }

      if (repeatToEnd.containsKey(i)) {
        Matcher rm = REPEAT_PATTERN.matcher(line);
        rm.matches();
        int count = Integer.parseInt(rm.group(1));
        int endIdx = repeatToEnd.get(i);
        for (int rep = 0; rep < count; rep++) {
          expandRange(lines, i + 1, endIdx, repeatToEnd, detector, poseHolder, out, errors);
          if (!errors.isEmpty()) {
            return;
          }
        }
        i = endIdx + 1;
        continue;
      }

      Instruction inst = parseInstruction(line, i, errors);
      if (inst != null) {
        ArmPose current = poseHolder[0];
        ArmPose next = computeNextPose(current, inst);
        if (detector != null && isMotionInstruction(inst.getAction()) && detector.collision(current, next)) {
          double tipHeight = detector.verticalDistance(
                  next.getShoulderVertical(),
                  next.getElbowVertical(),
                  next.getWristVertical()
          );
          errors.add(String.format(
                  "Line %d: command '%s' would cause a collision (target tip height: %.3f m).",
                  i + 1, line, tipHeight
          ));
        } else {
          poseHolder[0] = next;
          out.add(inst);
        }
      }
      i++;
    }
  }

  private static boolean isMotionInstruction(String action) {
    return Shoulder.ACTION_SV.equals(action)
            || Elbow.ACTION_EV.equals(action)
            || Wrist.ACTION_WV.equals(action)
            || ACTION_MOVE.equals(action)
            || ACTION_POSE.equals(action);
  }

  private static ArmPose computeNextPose(ArmPose current, Instruction inst) {
    switch (inst.getAction()) {
      case Shoulder.ACTION_SH:
        return current.withShoulderHorizontal(inst.getValue());
      case Shoulder.ACTION_SV:
        return current.withShoulderVertical(inst.getValue());
      case Elbow.ACTION_EV:
        return current.withElbowVertical(inst.getValue());
      case Wrist.ACTION_WR:
        return current.withWristRotation(inst.getValue());
      case Wrist.ACTION_WV:
        return current.withWristVertical(inst.getValue());
      case Clamp.ACTION_CO:
        return current.withClamp(Clamp.MIN);
      case Clamp.ACTION_CC:
        return current.withClamp(Clamp.MAX);
      case Clamp.ACTION_CS:
        return current.withClamp(inst.getValue());
      case ACTION_MOVE:
      case ACTION_POSE:
        return inst.getTargetPose() != null ? inst.getTargetPose() : current;
      default:
        return current;
    }
  }

  private static Instruction parseInstruction(String line, int lineIdx, List<String> errors) {
    // Check POSE <HOME|PARK>
    Matcher poseMatcher = POSE_PATTERN.matcher(line);
    if (poseMatcher.matches()) {
      String name = poseMatcher.group(1).toUpperCase();
      if ("HOME".equals(name)) {
        return new Instruction(lineIdx, line, ACTION_POSE, 0, ArmPose.HOME);
      } else if ("PARK".equals(name)) {
        return new Instruction(lineIdx, line, ACTION_POSE, 0, ArmPose.PARK);
      } else {
        errors.add("Line " + (lineIdx + 1) + ": unknown pose '" + name + "' (expected HOME or PARK).");
        return null;
      }
    }

    // Check MOVE sh,sv,ev,wr,wv,cs
    Matcher moveMatcher = MOVE_PATTERN.matcher(line);
    if (moveMatcher.matches()) {
      try {
        int sh = Integer.parseInt(moveMatcher.group(1));
        int sv = Integer.parseInt(moveMatcher.group(2));
        int ev = Integer.parseInt(moveMatcher.group(3));
        int wr = Integer.parseInt(moveMatcher.group(4));
        int wv = Integer.parseInt(moveMatcher.group(5));
        int cs = Integer.parseInt(moveMatcher.group(6));
        if (sh < -90 || sh > 90 || sv < -90 || sv > 90 || ev < -90 || ev > 90
                || wr < -90 || wr > 90 || wv < -90 || wv > 90
                || cs < Clamp.MIN || cs > Clamp.MAX) {
          errors.add("Line " + (lineIdx + 1) + ": MOVE angle out of joint limits in '" + line + "'.");
          return null;
        }
        return new Instruction(lineIdx, line, ACTION_MOVE, 0, new ArmPose(sh, sv, ev, wr, wv, cs));
      } catch (NumberFormatException ex) {
        errors.add("Line " + (lineIdx + 1) + ": invalid integer in MOVE '" + line + "'.");
        return null;
      }
    }

    // Check WAIT / SPEED / standard joint command
    String[] parsed = getValidCommand(line);
    if (parsed[COMMAND_ERROR] != null) {
      errors.add("Line " + (lineIdx + 1) + ": " + parsed[COMMAND_ERROR] + " ('" + line + "').");
      return null;
    }
    int val = Integer.parseInt(parsed[COMMAND_AMOUNT]);
    return new Instruction(lineIdx, line, parsed[COMMAND_ACTION], val, null);
  }

  /**
   * Executes a single command against the bound {@link SixDOFArmController}.
   */
  public boolean executeCommand(String command, int line) {
    if (armController == null) {
      return false;
    }
    List<String> errs = new ArrayList<>();
    Instruction inst = parseInstruction(command == null ? "" : command.trim(), line, errs);
    if (inst == null) {
      armController.notifyError(
              errs.isEmpty()
                      ? MessageFormat.format(armController.getExistingLabel(ERROR_INVALID_COMMAND), command, line + 1)
                      : errs.get(0)
      );
      return false;
    }
    return executeInstruction(inst);
  }

  /**
   * Executes a pre-parsed {@link Instruction}.
   */
  public boolean executeInstruction(Instruction inst) {
    if (armController == null || inst == null) {
      return false;
    }
    String action = inst.getAction();
    int val = inst.getValue();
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
    } else if (ACTION_SPEED.equals(action)) {
      armController.setSpeed(val);
    } else if (ACTION_RELAX.equals(action)) {
      armController.relaxServos();
    } else if (ACTION_POSE.equals(action) || ACTION_MOVE.equals(action)) {
      allowed = armController.moveToPose(inst.getTargetPose());
    } else if (ACTION_WAIT.equals(action)) {
      try {
        Thread.sleep(val);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return false;
      }
    } else {
      armController.notifyError(
              MessageFormat.format(
                      armController.getExistingLabel(ERROR_INVALID_COMMAND),
                      inst.getRawText(),
                      inst.getSourceLine() + 1
              )
      );
      return false;
    }

    if (!allowed) {
      armController.notifyError(
              String.format(
                      armController.getExistingLabel(ERROR_POSSIBLE_COLLISION),
                      inst.getRawText(),
                      inst.getSourceLine() + 1
              )
      );
      return false;
    }
    return true;
  }

  /**
   * Parses and validates a single-parameter (or parameterless) Pierin-oh! command.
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
      if (ACTION_WAIT.equals(action)) {
        pc = new PierinhoCommand(ACTION_WAIT, WAIT_MIN_MS, WAIT_MAX_MS);
      } else if (ACTION_SPEED.equals(action)) {
        pc = new PierinhoCommand(ACTION_SPEED, SPEED_MIN, SPEED_MAX);
      } else if (ACTION_RELAX.equals(action)) {
        pc = new PierinhoCommand(ACTION_RELAX);
      } else {
        retval[COMMAND_AMOUNT] = null;
        retval[COMMAND_ERROR] = ERROR_NO_COMMAND_FOUND;
        return retval;
      }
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
    } else if (ACTION_WAIT.equals(action) || ACTION_SPEED.equals(action)) {
      retval[COMMAND_AMOUNT] = null;
      retval[COMMAND_ERROR] = ERROR_INVALID_VALUE_FOR_COMMAND;
      return retval;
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
    return line.matches("^\\s*#.*$");
  }
}
