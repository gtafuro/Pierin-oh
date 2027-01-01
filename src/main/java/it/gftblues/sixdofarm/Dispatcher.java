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
import it.gftblues.sixdofarm.controllers.SerialCommunicatorListener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Dispatcher lies between the arm controller and the hardware.
 * 
 * <p>Every command sent to the robotic arm is tagged with a unique ID and
 * dispatched asynchronously by a dedicated worker thread so callers (including
 * the Swing EDT) are never blocked by inter-command pacing delays.</p>
 * 
 * <p>When the arm acknowledges completion via {@code ACK [<id>]}, the
 * dispatcher verifies FIFO ordering and logs any skipped/unacknowledged
 * commands.</p>
 * 
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class Dispatcher implements SerialCommunicatorListener {

  private static final Logger LOGGER = Logger.getLogger(Dispatcher.class.getName());

  private static final String INFO_IGNORED_DATA_FROM_ARM = "INFO_IGNORED_DATA_FROM_ARM";
  private static final String LOG_COMMAND_EXECUTED = "LOG_COMMAND_EXECUTED";
  private static final String LOG_COMMAND_NOT_EXECUTED = "LOG_COMMAND_NOT_EXECUTED";
  private static final String LOG_COMMAND_NOT_FOUND = "LOG_COMMAND_NOT_FOUND";
  private static final String LOG_COMMAND_SENT = "LOG_COMMAND_SENT";
  private static final String LOG_WRONG_DATA = "LOG_WRONG_DATA";
  private static final String LOG_CORRUPTED_DATA = "LOG_CORRUPTED_DATA";
  private static final String SYS_SIMULATING_COMMAND = "SYS_SIMULATING_COMMAND";

  private static final int INITIAL_IN_FLOW_CAPACITY = 256;
  private static final char ID_OPENING_CHAR = '[';
  private static final char ID_CLOSING_CHAR = ']';
  private static final char LF = '\n';
  private static final char CR = '\r';

  private static final AtomicLong NEXT_ID_COUNTER = new AtomicLong(1L);

  private final SixDOFArmController armController;
  private volatile int timeBetweenCommands;
  private volatile SerialCommunicator comm;
  private volatile boolean simulation = false;

  /**
   * Outgoing commands queued for asynchronous serial transmission.
   */
  private final BlockingQueue<ArmCommand> sendQueue = new LinkedBlockingQueue<>();

  /**
   * FIFO queue of commands sent and awaiting {@code ACK [id]} from the arm.
   */
  private final Deque<ArmCommand> pendingAckQueue = new ArrayDeque<>();

  private final AtomicBoolean running = new AtomicBoolean(true);
  private final Thread workerThread;

  /**
   * Incoming serial stream parsing state (guarded by {@code inFlowLock}).
   */
  private final Object inFlowLock = new Object();
  private final StringBuilder inFlow = new StringBuilder(INITIAL_IN_FLOW_CAPACITY);
  private final StringBuilder ignored = new StringBuilder(INITIAL_IN_FLOW_CAPACITY);
  private StringBuilder currentId = new StringBuilder();
  private boolean composingId = false;
  private int pos = 0;

  /**
   * State machine sentinel for {@code ^ACK\s\[[0-9]+\]$}.
   * Starts at 1 so an ACK on the very first line (without a preceding LF) is recognized.
   */
  private int ack = 1;

  /**
   * Constructor.
   * @param armController The arm controller (may be {@code null} in standalone tests).
   */
  public Dispatcher(SixDOFArmController armController) {
    this.armController = armController;
    this.comm = null;
    this.workerThread = new Thread(this::dispatchLoop, "Pierin-oh-Dispatcher");
    this.workerThread.setDaemon(true);
    this.workerThread.start();
  }

  private void dispatchLoop() {
    while (running.get() && !Thread.currentThread().isInterrupted()) {
      try {
        ArmCommand ac = sendQueue.take();
        SerialCommunicator currentComm = this.comm;
        if (!simulation && currentComm != null && currentComm.isConnected()) {
          int delayMs = this.timeBetweenCommands;
          if (delayMs > 0) {
            TimeUnit.MILLISECONDS.sleep(delayMs);
          }
          currentComm.writeToPort(ac.getMessage() + LF);
          logController(Level.INFO, LOG_COMMAND_SENT, ac.getMessage());
        } else {
          String label = armController != null
                  ? armController.getExistingLabel(SYS_SIMULATING_COMMAND)
                  : "Simulating command: %s";
          LOGGER.log(Level.FINE, String.format(label, ac.getMessage()));
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        break;
      } catch (Exception ex) {
        LOGGER.log(Level.SEVERE, "Error while dispatching command to serial port", ex);
      }
    }
  }

  /**
   * Stops the background dispatch worker thread cleanly.
   */
  public void shutdown() {
    running.set(false);
    workerThread.interrupt();
  }

  public SerialCommunicator getComm() {
    return comm;
  }

  public void setComm(SerialCommunicator comm) {
    SerialCommunicator previous = this.comm;
    if (previous != null) {
      previous.removeListener(this);
    }
    this.comm = comm;
    if (comm != null) {
      comm.addListener(this);
    }
  }

  public boolean isSimulation() {
    return simulation;
  }

  public void setSimulation(boolean simulation) {
    this.simulation = simulation;
  }

  public int getTimeBetweenCommands() {
    return timeBetweenCommands;
  }

  public void setTimeBetweenCommands(int timeBetweenCommands) {
    this.timeBetweenCommands = Math.max(0, timeBetweenCommands);
  }

  /**
   * Returns the number of commands currently awaiting acknowledgement.
   * @return The count of unacknowledged commands.
   */
  public int getPendingCount() {
    synchronized (pendingAckQueue) {
      return pendingAckQueue.size();
    }
  }

  /**
   * Adds a new command to be sent to the robotic arm asynchronously.
   * @param command The command to be sent.
   * @return The newly generated unique ID for the command.
   */
  public String addCommand(String command) {
    long millis = System.currentTimeMillis();
    String id = String.format("%d%d", millis, NEXT_ID_COUNTER.getAndIncrement());
    ArmCommand ac = new ArmCommand(command, id);
    synchronized (pendingAckQueue) {
      pendingAckQueue.addLast(ac);
    }
    sendQueue.offer(ac);
    return id;
  }

  @Override
  public void notifyError(String error) {
    LOGGER.log(Level.SEVERE, "Serial communicator error: {0}", error);
    if (armController != null) {
      armController.log(Level.SEVERE, error);
      armController.notifyError(error);
    }
  }

  @Override
  public void notifyMessage(String message) {
    if (message == null || message.isEmpty()) {
      return;
    }
    synchronized (inFlowLock) {
      inFlow.append(message);
      processIncomingFlow();
    }
  }

  /**
   * Processes incoming serial chunks one character at a time looking for
   * {@code ACK [<digits>]}. Must be called while holding {@code inFlowLock}.
   */
  private void processIncomingFlow() {
    for (; pos < inFlow.length(); pos++) {
      char curr = inFlow.charAt(pos);
      if (curr == LF) {
        if (ignored.length() > 0) {
          logController(Level.INFO, INFO_IGNORED_DATA_FROM_ARM, ignored.toString());
          ignored.setLength(0);
        }
        composingId = false;
        ack = 1;
      } else if (curr == CR) {
        // Ignore CR in CRLF sequences
      } else if (ack == 1 && curr == 'A') {
        ack = 2;
      } else if (ack == 2 && curr == 'C') {
        ack = 3;
      } else if (ack == 3 && curr == 'K') {
        ack = 4;
      } else if (ack == 4 && curr == ' ') {
        ack = 5;
      } else if (ack == 5 && curr == ID_OPENING_CHAR) {
        if (composingId) {
          ack = 0;
          composingId = false;
          logController(Level.SEVERE, LOG_CORRUPTED_DATA);
        } else {
          composingId = true;
          currentId = new StringBuilder();
        }
      } else if (ack == 5 && curr == ID_CLOSING_CHAR) {
        ack = 0;
        if (composingId && currentId.length() > 0) {
          composingId = false;
          removeId(currentId.toString());
        } else {
          composingId = false;
          String wrongData = inFlow.substring(0, pos + 1);
          logController(Level.SEVERE, LOG_WRONG_DATA, wrongData);
        }
      } else if (composingId) {
        if (curr >= '0' && curr <= '9') {
          currentId.append(curr);
        } else {
          ack = 0;
          composingId = false;
          logController(Level.SEVERE, LOG_CORRUPTED_DATA);
        }
      } else {
        ack = 0;
        ignored.append(curr);
      }
    }
    inFlow.delete(0, pos);
    pos = 0;
  }

  /**
   * Removes the acknowledged ID (and any skipped earlier commands) from the FIFO queue.
   * @param id The acknowledged command ID.
   */
  private void removeId(String id) {
    ArmCommand matched = null;
    List<ArmCommand> skipped = new ArrayList<>();

    synchronized (pendingAckQueue) {
      Iterator<ArmCommand> iter = pendingAckQueue.iterator();
      while (iter.hasNext()) {
        ArmCommand item = iter.next();
        if (item.getId().equals(id)) {
          matched = item;
          break;
        }
        skipped.add(item);
      }

      if (matched != null) {
        for (ArmCommand s : skipped) {
          pendingAckQueue.remove(s);
        }
        pendingAckQueue.remove(matched);
      }
    }

    if (matched != null) {
      logController(Level.INFO, LOG_COMMAND_EXECUTED, matched);
      if (!skipped.isEmpty()) {
        logController(Level.SEVERE, LOG_CORRUPTED_DATA);
        for (ArmCommand s : skipped) {
          logController(Level.SEVERE, LOG_COMMAND_NOT_EXECUTED, s);
        }
      }
    } else {
      logController(Level.INFO, LOG_COMMAND_NOT_FOUND, id);
    }
  }

  private void logController(Level level, String key) {
    if (armController != null) {
      armController.log(level, armController.getExistingLabel(key));
    }
  }

  private void logController(Level level, String key, Object param) {
    if (armController != null) {
      armController.log(level, key, param);
    }
  }
}
