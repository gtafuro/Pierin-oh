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

import it.gftblues.sixdofarm.controllers.SerialCommunicator;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Command-line interface for verifying and executing {@code .piho} scripts
 * without launching the Swing GUI.
 *
 * <p>Examples:</p>
 * <pre>
 *   java -jar Pierin-oh.jar --verify script.piho
 *   java -jar Pierin-oh.jar --simulate --run script.piho
 *   java -jar Pierin-oh.jar --port /dev/ttyUSB0 --baud 115200 --run script.piho
 * </pre>
 *
 * @since 1.1
 */
public final class PierinhoCLI {

  private PierinhoCLI() {
  }

  public static int run(String[] args, PrintStream out, PrintStream err) {
    String verifyFile = null;
    String runFile = null;
    String port = null;
    int baud = 115200;
    boolean simulate = false;

    for (int i = 0; i < args.length; i++) {
      String arg = args[i];
      switch (arg) {
        case "-h":
        case "--help":
          printUsage(out);
          return 0;
        case "--simulate":
          simulate = true;
          break;
        case "--verify":
          if (i + 1 >= args.length) {
            err.println("Missing file argument for --verify");
            return 2;
          }
          verifyFile = args[++i];
          break;
        case "--run":
          if (i + 1 >= args.length) {
            err.println("Missing file argument for --run");
            return 2;
          }
          runFile = args[++i];
          break;
        case "--port":
          if (i + 1 >= args.length) {
            err.println("Missing port name for --port");
            return 2;
          }
          port = args[++i];
          break;
        case "--baud":
          if (i + 1 >= args.length) {
            err.println("Missing baud rate for --baud");
            return 2;
          }
          try {
            baud = Integer.parseInt(args[++i]);
          } catch (NumberFormatException ex) {
            err.println("Invalid baud rate: " + args[i]);
            return 2;
          }
          break;
        default:
          err.println("Unknown option: " + arg);
          printUsage(err);
          return 2;
      }
    }

    if (verifyFile == null && runFile == null) {
      printUsage(err);
      return 2;
    }

    if (verifyFile != null) {
      return handleVerify(verifyFile, out, err);
    }

    return handleRun(runFile, port, baud, simulate, out, err);
  }

  private static int handleVerify(String filePath, PrintStream out, PrintStream err) {
    String source;
    try {
      source = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      err.println("Cannot read file: " + filePath + " (" + ex.getMessage() + ")");
      return 1;
    }

    CollisionDetector detector = new CollisionDetector();
    PierinhoLanguage.VerificationResult result =
            PierinhoLanguage.verifyProgram(source, ArmPose.HOME, detector);
    if (result.isValid()) {
      out.printf("OK: %s verified (%d step(s), %d motion(s), final pose: %s)%n",
              filePath, result.getSimulatedSteps(), result.getSimulatedMotions(), result.getFinalPose());
      return 0;
    }

    err.printf("Verification failed for %s with %d error(s):%n", filePath, result.getErrors().size());
    for (String error : result.getErrors()) {
      err.println("  - " + error);
    }
    return 1;
  }

  private static int handleRun(
          String filePath,
          String port,
          int baud,
          boolean simulate,
          PrintStream out,
          PrintStream err
  ) {
    String source;
    try {
      source = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      err.println("Cannot read file: " + filePath + " (" + ex.getMessage() + ")");
      return 1;
    }

    if (!simulate && (port == null || port.isBlank())) {
      err.println("Specify --port <serialPort> or --simulate when using --run.");
      return 2;
    }

    SerialCommunicator comm = null;
    if (!simulate) {
      comm = new SerialCommunicator();
      comm.setComPortName(port);
      comm.setDataRate(baud);
      try {
        comm.connect();
      } catch (IOException ex) {
        err.println("Failed to open serial port " + port + ": " + ex.getMessage());
        return 1;
      }
    }

    SixDOFArmController controller = new SixDOFArmController(comm, null, null, null);
    controller.setSimulationMode(simulate);
    try {
      PierinhoLanguage.VerificationResult verification = controller.verifyProgram(source);
      if (!verification.isValid()) {
        err.println("Program verification failed:");
        for (String error : verification.getErrors()) {
          err.println("  - " + error);
        }
        return 1;
      }

      out.printf("Executing %s (%d motion(s), mode=%s)...%n",
              filePath, verification.getSimulatedMotions(), simulate ? "simulation" : port);

      controller.runProgram(source, out::println);
      while (controller.isProgramRunning()) {
        try {
          Thread.sleep(25L);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          controller.abortProgram();
          err.println("Execution interrupted.");
          return 130;
        }
      }
      out.println("Done. Final pose: " + controller.getCurrentPose());
      return 0;
    } finally {
      controller.shutdown();
    }
  }

  private static void printUsage(PrintStream stream) {
    stream.println("Pierin-oh! CLI");
    stream.println("Usage:");
    stream.println("  java -jar Pierin-oh.jar                           Launch GUI");
    stream.println("  java -jar Pierin-oh.jar --verify <file.piho>      Validate syntax & collision dry-run");
    stream.println("  java -jar Pierin-oh.jar --simulate --run <file>   Execute program in simulation mode");
    stream.println("  java -jar Pierin-oh.jar --port <PORT> [--baud 115200] --run <file>");
  }
}
