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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link PierinhoLanguage}.
 */
public class PierinhoLanguageTest {

  private static final String ACTION_1 = "SV";
  private static final String AMOUNT_1 = "23";
  private static final String COMMAND_1 = ACTION_1 + AMOUNT_1;

  @Test
  public void testRunWithoutControllerDoesNotThrow() {
    PierinhoLanguage instance = new PierinhoLanguage();
    assertDoesNotThrow(() -> instance.run(""));
  }

  @Test
  public void testExecuteCommandWithoutControllerReturnsFalse() {
    PierinhoLanguage instance = new PierinhoLanguage();
    assertFalse(instance.executeCommand(COMMAND_1, 0));
  }

  @Test
  public void testGetValidCommandStandardAndNegative() {
    assertArrayEquals(
            new String[]{"SV", "23", null},
            PierinhoLanguage.getValidCommand("SV23")
    );
    assertArrayEquals(
            new String[]{"WR", "-90", null},
            PierinhoLanguage.getValidCommand("  wr-90  ")
    );
    assertArrayEquals(
            new String[]{"SH", "0", null},
            PierinhoLanguage.getValidCommand("SH")
    );
    assertArrayEquals(
            new String[]{"CO", "0", null},
            PierinhoLanguage.getValidCommand("CO")
    );
    assertArrayEquals(
            new String[]{"CS", "70", null},
            PierinhoLanguage.getValidCommand("CS70")
    );
  }

  @Test
  public void testGetValidCommandRejectsInvalidSyntax() {
    String[] digitsOnly = PierinhoLanguage.getValidCommand("12345");
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND, digitsOnly[PierinhoLanguage.COMMAND_ERROR]);

    String[] empty = PierinhoLanguage.getValidCommand("   ");
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND, empty[PierinhoLanguage.COMMAND_ERROR]);

    String[] nullCmd = PierinhoLanguage.getValidCommand(null);
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND, nullCmd[PierinhoLanguage.COMMAND_ERROR]);

    String[] garbageMiddle = PierinhoLanguage.getValidCommand("SVabc20");
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND, garbageMiddle[PierinhoLanguage.COMMAND_ERROR]);

    String[] unknownAction = PierinhoLanguage.getValidCommand("ZZ10");
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND, unknownAction[PierinhoLanguage.COMMAND_ERROR]);
  }

  @Test
  public void testGetValidCommandRejectsInvalidParameters() {
    String[] unexpected = PierinhoLanguage.getValidCommand("CO10");
    assertEquals(PierinhoLanguage.ERROR_UNEXPECTED_VALUE, unexpected[PierinhoLanguage.COMMAND_ERROR]);

    String[] outOfRangeHigh = PierinhoLanguage.getValidCommand("SV95");
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND, outOfRangeHigh[PierinhoLanguage.COMMAND_ERROR]);

    String[] outOfRangeLow = PierinhoLanguage.getValidCommand("CS10");
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND, outOfRangeLow[PierinhoLanguage.COMMAND_ERROR]);

    String[] overflow = PierinhoLanguage.getValidCommand("SV999999999999999");
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND, overflow[PierinhoLanguage.COMMAND_ERROR]);
  }

  @Test
  public void testGetCommandListMatchesAllJointCommands() {
    Map<String, PierinhoCommand> expected = new HashMap<>();
    expected.putAll(new Shoulder().getCommands());
    expected.putAll(new Elbow().getCommands());
    expected.putAll(new Wrist().getCommands());
    expected.putAll(new Clamp().getCommands());

    Set<String> actual = new HashSet<>(Arrays.asList(PierinhoLanguage.getCommandList()));
    assertEquals(expected.keySet(), actual);
  }

  @Test
  public void testGetCommand() {
    PierinhoCommand expResult = new PierinhoCommand(ACTION_1, -90, 90);
    assertEquals(expResult, PierinhoLanguage.getCommand(ACTION_1));
    assertEquals(expResult, PierinhoLanguage.getCommand("sv"));
    assertNull(PierinhoLanguage.getCommand(null));
  }

  @Test
  public void testIsComment() {
    assertTrue(PierinhoLanguage.isComment("#"));
    assertTrue(PierinhoLanguage.isComment("   # indented comment"));
    assertFalse(PierinhoLanguage.isComment("SV20 # inline"));
    assertFalse(PierinhoLanguage.isComment(null));
  }

  @Test
  public void testExtendedCommandsWaitSpeedPoseMoveAndRepeat() {
    CollisionDetector cd = new CollisionDetector();
    String program = String.join("\n",
            "# Extended .piho test",
            "SPEED 75",
            "POSE HOME",
            "REPEAT 3",
            "  SH20",
            "  WAIT 100",
            "  SH-20",
            "END",
            "MOVE 0,45,45,0,-45,50",
            "POSE PARK"
    );
    PierinhoLanguage.VerificationResult res = PierinhoLanguage.verifyProgram(program, ArmPose.HOME, cd);
    assertTrue(res.isValid(), () -> "Errors: " + res.getErrors());
    // 2 setup + 3*3 loop + 2 tail = 13 expanded instructions
    assertEquals(13, res.getInstructions().size());
    assertEquals(ArmPose.PARK, res.getFinalPose());
  }

  @Test
  public void testVerifyProgramDetectsUnbalancedLoopAndDryRunCollision() {
    CollisionDetector cd = new CollisionDetector();

    PierinhoLanguage.VerificationResult unclosed = PierinhoLanguage.verifyProgram("REPEAT 2\nSH10\n", ArmPose.HOME, cd);
    assertFalse(unclosed.isValid());

    PierinhoLanguage.VerificationResult collision = PierinhoLanguage.verifyProgram("SV90\nEV90\n", ArmPose.HOME, cd);
    assertFalse(collision.isValid());
  }
}
