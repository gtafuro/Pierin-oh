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

import it.gftblues.sixdofarm.ui.SixDOFArmControllerUI;
import it.gftblues.sixdofarm.ui.SixDOFArmResources;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Asynchronous, abortable runner for {@code .piho} programs with pre-execution
 * static validation and collision dry-run.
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

  /**
   * Aborts the currently running program (if any) and issues an emergency stop
   * to the robotic arm.
   */
  public void abort() {
    abortRequested.set(true);
    Thread t = this.runnerThread;
    if (t != null) {
      t.interrupt();
    }
    controller.emergencyStop();
  }

  /**
   * Verifies and runs {@code program} on a background daemon thread.
   *
   * @param program Program source text.
   * @param ui Optional UI for status messages.
   * @return {@code true} if execution started, {@code false} if already running or invalid.
   */
  public boolean start(String program, SixDOFArmControllerUI ui) {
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

    // Pre-run static verification + collision dry-run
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

    Thread runner = new Thread(() -> {
      try {
        PierinhoLanguage lang = new PierinhoLanguage(controller);
        controller.log(Level.INFO, "LOG_EXECUTING_PROGRAM", displayPath);
        if (ui != null) {
          ui.notifyProgramMessage(Level.INFO, "LOG_EXECUTING_PROGRAM", displayPath);
        }

        boolean aborted = false;
        for (PierinhoLanguage.Instruction inst : verification.getInstructions()) {
          if (abortRequested.get() || Thread.currentThread().isInterrupted()) {
            aborted = true;
            break;
          }
          if (!lang.executeInstruction(inst)) {
            aborted = true;
            break;
          }
        }

        if (aborted) {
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
}
