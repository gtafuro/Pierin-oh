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

  @Test
  public void testRunWithoutControllerDoesNotThrow() {
    PierinhoLanguage instance = new PierinhoLanguage();
    assertDoesNotThrow(() -> instance.run(""));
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
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND,
            PierinhoLanguage.getValidCommand("12345")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND,
            PierinhoLanguage.getValidCommand("   ")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND,
            PierinhoLanguage.getValidCommand(null)[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND,
            PierinhoLanguage.getValidCommand("SVabc20")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_NO_COMMAND_FOUND,
            PierinhoLanguage.getValidCommand("ZZ10")[PierinhoLanguage.COMMAND_ERROR]);
  }

  @Test
  public void testGetValidCommandRejectsInvalidParameters() {
    assertEquals(PierinhoLanguage.ERROR_UNEXPECTED_VALUE,
            PierinhoLanguage.getValidCommand("CO10")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND,
            PierinhoLanguage.getValidCommand("SV95")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND,
            PierinhoLanguage.getValidCommand("CS10")[PierinhoLanguage.COMMAND_ERROR]);
    assertEquals(PierinhoLanguage.ERROR_INVALID_VALUE_FOR_COMMAND,
            PierinhoLanguage.getValidCommand("SV999999999999999")[PierinhoLanguage.COMMAND_ERROR]);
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
    assertTrue(PierinhoLanguage.isComment("   // slash comment"));
    assertFalse(PierinhoLanguage.isComment("arm.home()"));
    assertFalse(PierinhoLanguage.isComment(null));
  }

  @Test
  public void testVerifyProgramAcceptsModernScriptAndRejectsCollision() {
    CollisionDetector cd = new CollisionDetector();
    String validScript = String.join("\n",
            "arm.speed(75)",
            "arm.home()",
            "repeat (3) {",
            "  arm.sh(20)",
            "  wait(50)",
            "  arm.sh(-20)",
            "}",
            "arm.move(0, 45, 45, 0, -45, 50)",
            "arm.park()"
    );
    PierinhoLanguage.VerificationResult ok = PierinhoLanguage.verifyProgram(validScript, ArmPose.HOME, cd);
    assertTrue(ok.isValid(), () -> "Errors: " + ok.getErrors());
    assertEquals(ArmPose.PARK, ok.getFinalPose());
    assertTrue(ok.getSimulatedMotions() >= 9);

    PierinhoLanguage.VerificationResult bad = PierinhoLanguage.verifyProgram(
            "arm.home()\narm.sv(90)\narm.ev(90)\n", ArmPose.HOME, cd
    );
    assertFalse(bad.isValid());
    assertTrue(bad.getErrors().get(0).contains("collision"));
  }
}
