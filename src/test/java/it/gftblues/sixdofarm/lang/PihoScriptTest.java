package it.gftblues.sixdofarm.lang;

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

import it.gftblues.sixdofarm.ArmPose;
import it.gftblues.sixdofarm.CollisionDetector;
import it.gftblues.sixdofarm.PierinhoLanguage;
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive unit tests for Pierin-oh! Script 2.0 (Lexer, Parser, AST,
 * Interpreter, robotics primitives, sensors, watchers, and safety guards).
 */
public class PihoScriptTest {

  @Test
  public void testVariablesConstantsFunctionsRecursionAndControlFlow() {
    String script = String.join("\n",
            "const LIMIT = 5",
            "fn fact(n) {",
            "  if (n <= 1) { return 1 }",
            "  return n * fact(n - 1)",
            "}",
            "let sum = 0",
            "for (let i = 1; i <= LIMIT; i += 1) {",
            "  if (i == 3) { continue }",
            "  sum += i",
            "}",
            "let f5 = fact(5)",
            "print(\"sum=\", sum, \"fact5=\", f5)",
            "arm.sh(sum * 2)"
    );

    List<String> outputs = new ArrayList<>();
    VirtualArmDriver arm = new VirtualArmDriver(ArmPose.HOME, new CollisionDetector());
    PihoInterpreter interp = new PihoInterpreter(arm, new SensorRegistry(), false, () -> false, outputs::add);
    assertTrue(interp.execute(Parser.parse(script)));

    assertEquals(1, outputs.size());
    assertEquals("sum= 12 fact5= 120", outputs.get(0));
    assertEquals(24, arm.getCurrentPose().getShoulderHorizontal());
  }

  @Test
  public void testVec3PoseListsForInAndInverseKinematics() {
    String script = String.join("\n",
            "arm.home()",
            "let offset = vec3(0.0, 0.0, 0.04)",
            "let base = vec3(0.0, 0.22, 0.16)",
            "let waypoints = [base + offset, base, base + offset]",
            "for (let pt in waypoints) {",
            "  arm.goto(pt, 70)",
            "}",
            "let cur = arm.pose()",
            "let pos = arm.position()",
            "print(\"z_ok=\", pos.z > 0.18, \"sh=\", cur.sh)"
    );

    List<String> outputs = new ArrayList<>();
    VirtualArmDriver arm = new VirtualArmDriver(ArmPose.HOME, new CollisionDetector());
    PihoInterpreter interp = new PihoInterpreter(arm, new SensorRegistry(), false, () -> false, outputs::add);
    assertTrue(interp.execute(Parser.parse(script)));

    assertEquals("z_ok= true sh= 0", outputs.get(0));
    assertEquals(4, arm.getMotionCount());
  }

  @Test
  public void testSensorReadWaitUntilAndReactiveWatch() throws Exception {
    SensorRegistry sensors = new SensorRegistry();
    sensors.set("distance", 0.50);
    sensors.set("force", 1.0);

    // Trigger sensor asynchronously from another thread after 60 ms
    Thread sensorSim = new Thread(() -> {
      try {
        Thread.sleep(60L);
        sensors.set("distance", 0.08);
        Thread.sleep(40L);
        sensors.set("force", 9.5);
      } catch (InterruptedException ignored) {
        Thread.currentThread().interrupt();
      }
    });
    sensorSim.setDaemon(true);
    sensorSim.start();

    String script = String.join("\n",
            "let overload_triggered = false",
            "watch \"overload\" when (sensor.read(\"force\") > 8.0) {",
            "  overload_triggered = true",
            "  arm.open()",
            "  unwatch \"overload\"",
            "}",
            "if (wait_until(sensor.read(\"distance\") < 0.12, 1000)) {",
            "  arm.clamp(75)",
            "}",
            "wait(120)",
            "print(\"overload=\", overload_triggered, \"clamp=\", arm.pose().cs)"
    );

    List<String> outputs = new ArrayList<>();
    VirtualArmDriver arm = new VirtualArmDriver(ArmPose.HOME, new CollisionDetector());
    PihoInterpreter interp = new PihoInterpreter(arm, sensors, false, () -> false, outputs::add);
    assertTrue(interp.execute(Parser.parse(script)));

    assertEquals("overload= true clamp= 20", outputs.get(0));
  }

  @Test
  public void testConstReassignmentInfiniteLoopAndCollisionErrors() {
    VirtualArmDriver arm = new VirtualArmDriver(ArmPose.HOME, new CollisionDetector());

    PihoException constErr = assertThrows(PihoException.class, () -> {
      PihoInterpreter i = new PihoInterpreter(arm, new SensorRegistry(), true, () -> false, null);
      i.execute(Parser.parse("const X = 10\nX = 20\n"));
    });
    assertTrue(constErr.getMessage().contains("constant"));

    PihoException loopErr = assertThrows(PihoException.class, () -> {
      PihoInterpreter i = new PihoInterpreter(arm, new SensorRegistry(), true, () -> false, null, 200, 16);
      i.execute(Parser.parse("while (true) { let a = 1 }\n"));
    });
    assertTrue(loopErr.getMessage().contains("maximum step limit"));

    PihoException colErr = assertThrows(PihoException.class, () -> {
      PihoInterpreter i = new PihoInterpreter(arm, new SensorRegistry(), true, () -> false, null);
      i.execute(Parser.parse("arm.home()\narm.sv(90)\narm.ev(90)\n"));
    });
    assertEquals(3, colErr.getLine());
    assertTrue(colErr.getMessage().contains("collision"));
  }

  @Test
  public void testAllShippedSampleScriptsVerifyCleanly() throws Exception {
    CollisionDetector cd = new CollisionDetector();
    String[] samples = {
      "src/main/piho/Hello World.piho",
      "src/main/piho/My Yakult.piho",
      "src/main/piho/Sensor Pick And Place.piho"
    };
    for (String sample : samples) {
      String src = Files.readString(Path.of(sample), StandardCharsets.UTF_8);
      PierinhoLanguage.VerificationResult res = PierinhoLanguage.verifyProgram(src, ArmPose.HOME, cd);
      assertTrue(res.isValid(), () -> sample + " failed verification: " + res.getErrors());
      assertTrue(res.getSimulatedMotions() > 0, () -> sample + " produced no arm motions");
    }
  }
}
