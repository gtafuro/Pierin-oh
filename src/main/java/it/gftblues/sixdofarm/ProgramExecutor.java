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

import it.gftblues.sixdofarm.lang.ArmDriver;
import it.gftblues.sixdofarm.lang.PihoException;
import it.gftblues.sixdofarm.lang.PihoInterpreter;
import it.gftblues.sixdofarm.ui.SixDOFArmControllerUI;
import it.gftblues.sixdofarm.ui.SixDOFArmResources;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Asynchronous, abortable runner for Pierin-oh! Script 2.0 ({@code .piho})
 * programs with pre-execution dry-run collision verification and live sensor
 * integration.
 *
 * @since 1.1
 */
public class ProgramExecutor {

  private final SixDOFArmController controller;
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final AtomicBoolean abortRequested = new AtomicBoolean(false);
  private volatile Thread runnerThread = null;

  public ProgramExecutor(SixDOFArmController controller) {
    this.controller = controller;
  }

  public boolean isRunning() {
    return running.get();
  }

  public void abort() {
    abortRequested.set(true);
    Thread t = this.runnerThread;
    if (t != null) {
      t.interrupt();
    }
    controller.emergencyStop();
  }

  public boolean start(String program, SixDOFArmControllerUI ui) {
    return start(program, ui, null);
  }

  public boolean start(String program, SixDOFArmControllerUI ui, Consumer<String> printSink) {
    if (program == null) {
      return false;
    }
    if (!running.compareAndSet(false, true)) {
      return false;
    }
    abortRequested.set(false);

    String pathname = (ui != null) ? ui.getProgramPathname() : null;
    final String displayPath = (pathname == null || pathname.isBlank())
            ? SixDOFArmResources.getString("COMMON_UNKNOWN")
            : pathname;

    // Pre-run static verification + trajectory collision dry-run
    PierinhoLanguage.VerificationResult verification = controller.verifyProgram(program);
    if (!verification.isValid()) {
      running.set(false);
      for (String err : verification.getErrors()) {
        controller.log(Level.SEVERE, err);
        if (ui != null) {
          ui.notifyProgramMessage(Level.SEVERE, err);
        }
      }
      if (ui != null) {
        ui.notifyProgramMessage(Level.SEVERE, "LOG_ABORTED_PROGRAM", displayPath);
      }
      return false;
    }

    Consumer<String> outputHandler = msg -> {
      if (printSink != null) {
        printSink.accept(msg);
      }
      if (ui != null) {
        ui.notifyProgramMessage(Level.INFO, msg);
      }
    };

    ArmDriver liveDriver = new ControllerArmDriver(controller);

    Thread runner = new Thread(() -> {
      try {
        controller.log(Level.INFO, "LOG_EXECUTING_PROGRAM", displayPath);
        if (ui != null) {
          ui.notifyProgramMessage(Level.INFO, "LOG_EXECUTING_PROGRAM", displayPath);
        }

        PihoInterpreter interpreter = new PihoInterpreter(
                liveDriver,
                controller.getSensorRegistry(),
                false,
                abortRequested::get,
                outputHandler
        );

        boolean completed;
        try {
          completed = interpreter.execute(verification.getStatements());
        } catch (PihoException ex) {
          controller.log(Level.SEVERE, ex.getMessage());
          if (ui != null) {
            ui.notifyProgramMessage(Level.SEVERE, ex.getMessage());
          }
          completed = false;
        }

        if (!completed) {
          controller.log(Level.SEVERE, "LOG_ABORTED_PROGRAM", displayPath);
          if (ui != null) {
            ui.notifyProgramMessage(Level.SEVERE, "LOG_ABORTED_PROGRAM", displayPath);
          }
        } else {
          controller.log(Level.INFO, "LOG_FINISHED_EXECUTING_PROGRAM", displayPath);
          if (ui != null) {
            ui.notifyProgramMessage(Level.INFO, "LOG_FINISHED_EXECUTING_PROGRAM", displayPath);
          }
        }
      } finally {
        runnerThread = null;
        running.set(false);
      }
    }, "Pierin-oh-ProgramRunner");
    runner.setDaemon(true);
    this.runnerThread = runner;
    runner.start();
    return true;
  }

  private static final class ControllerArmDriver implements ArmDriver {
    private final SixDOFArmController ctrl;

    ControllerArmDriver(SixDOFArmController ctrl) {
      this.ctrl = ctrl;
    }

    @Override
    public ArmPose getCurrentPose() {
      return ctrl.getCurrentPose();
    }

    @Override
    public CollisionDetector getGeometry() {
      return ctrl.getCollisionDetector();
    }

    @Override
    public boolean moveShoulderHorizontal(int deg) {
      ctrl.moveShoulderHorizontally(deg);
      return true;
    }

    @Override
    public boolean moveShoulderVertical(int deg) {
      return ctrl.moveShoulderVertically(deg);
    }

    @Override
    public boolean moveElbowVertical(int deg) {
      return ctrl.moveElbowVertically(deg);
    }

    @Override
    public boolean rotateWrist(int deg) {
      ctrl.rotateWrist(deg);
      return true;
    }

    @Override
    public boolean moveWristVertical(int deg) {
      return ctrl.moveWristVertically(deg);
    }

    @Override
    public boolean setClamp(int deg) {
      ctrl.setClamp(deg);
      return true;
    }

    @Override
    public boolean openClamp() {
      ctrl.openClamp();
      return true;
    }

    @Override
    public boolean closeClamp() {
      ctrl.closeClamp();
      return true;
    }

    @Override
    public boolean moveToPose(ArmPose pose) {
      return ctrl.moveToPose(pose);
    }

    @Override
    public boolean moveToCartesian(double x, double y, double z, double pitchDeg) {
      return ctrl.moveToCartesian(x, y, z, pitchDeg);
    }

    @Override
    public void setSpeed(int speedPercent) {
      ctrl.setSpeed(speedPercent);
    }

    @Override
    public void relax() {
      ctrl.relaxServos();
    }

    @Override
    public void stop() {
      ctrl.emergencyStop();
    }
  }
}
