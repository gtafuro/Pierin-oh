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
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Dispatcher lies between the arm controller and the hardware.
 *
 * <p>Features:</p>
 * <ul>
 *   <li>Asynchronous background worker thread (never blocks callers / Swing EDT)</li>
 *   <li>Stop-and-wait flow control driven by {@code ACK [<id>]} from Arduino (with timeout)</li>
 *   <li>Latest-wins coalescing via {@link #addLiveCommand(String, String)} for continuous inputs
 *       (gamepad, face tracking) so stale targets never pile up</li>
 *   <li>Priority {@link #sendEmergencyStop()} that flushes queued commands and halts motion</li>
 * </ul>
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
  private volatile SensorRegistry sensorRegistry;
  private volatile int timeBetweenCommands = SixDOFArmConfiguration.DEFAULT_TIME_BETWEEN_COMMANDS;
  private volatile int ackTimeoutMs = SixDOFArmConfiguration.DEFAULT_ACK_TIMEOUT_MS;
  private volatile boolean ackFlowControl = true;
  private volatile SerialCommunicator comm;
  private volatile boolean simulation = false;

  /**
   * Reliable FIFO commands and latest-wins live slots, guarded by {@code queueLock}.
   */
  private final Object queueLock = new Object();
  private final Deque<ArmCommand> reliableQueue = new ArrayDeque<>();
  private final Map<String, ArmCommand> liveSlots = new LinkedHashMap<>();

  /**
   * FIFO queue of commands sent/queued and awaiting {@code ACK [id]} from the arm.
   */
  private final Deque<ArmCommand> pendingAckQueue = new ArrayDeque<>();

  /**
   * Latches for stop-and-wait ACK synchronization keyed by command ID.
   */
  private final Map<String, CountDownLatch> inFlightLatches = new ConcurrentHashMap<>();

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
        ArmCommand ac = takeNextCommand();
        if (ac == null) {
          continue;
        }
        SerialCommunicator currentComm = this.comm;
        if (!simulation && currentComm != null && currentComm.isConnected()) {
          if (ackFlowControl) {
            CountDownLatch latch = new CountDownLatch(1);
            inFlightLatches.put(ac.getId(), latch);
            currentComm.writeToPort(ac.getMessage() + LF);
            logController(Level.INFO, LOG_COMMAND_SENT, ac.getMessage());
            try {
              boolean acked = latch.await(ackTimeoutMs, TimeUnit.MILLISECONDS);
              if (!acked) {
                LOGGER.log(Level.WARNING, "Timed out waiting for ACK [{0}]", ac.getId());
              }
            } finally {
              inFlightLatches.remove(ac.getId());
            }
          } else {
            int delayMs = this.timeBetweenCommands;
            if (delayMs > 0) {
              TimeUnit.MILLISECONDS.sleep(delayMs);
            }
            currentComm.writeToPort(ac.getMessage() + LF);
            logController(Level.INFO, LOG_COMMAND_SENT, ac.getMessage());
          }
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

  private ArmCommand takeNextCommand() throws InterruptedException {
    synchronized (queueLock) {
      while (running.get() && reliableQueue.isEmpty() && liveSlots.isEmpty()) {
        queueLock.wait();
      }
      if (!running.get()) {
        return null;
      }
      if (!reliableQueue.isEmpty()) {
        return reliableQueue.pollFirst();
      }
      Iterator<Map.Entry<String, ArmCommand>> it = liveSlots.entrySet().iterator();
      if (it.hasNext()) {
        ArmCommand ac = it.next().getValue();
        it.remove();
        synchronized (pendingAckQueue) {
          pendingAckQueue.addLast(ac);
        }
        return ac;
      }
      return null;
    }
  }

  /**
   * Stops the background dispatch worker thread cleanly.
   */
  public void shutdown() {
    running.set(false);
    releaseAllInFlightLatches();
    synchronized (queueLock) {
      queueLock.notifyAll();
    }
    workerThread.interrupt();
  }

  private void releaseAllInFlightLatches() {
    for (CountDownLatch latch : inFlightLatches.values()) {
      latch.countDown();
    }
    inFlightLatches.clear();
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

  public void setSensorRegistry(SensorRegistry sensorRegistry) {
    this.sensorRegistry = sensorRegistry;
  }

  public SensorRegistry getSensorRegistry() {
    return sensorRegistry;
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

  public int getAckTimeoutMs() {
    return ackTimeoutMs;
  }

  public void setAckTimeoutMs(int ackTimeoutMs) {
    this.ackTimeoutMs = Math.max(100, ackTimeoutMs);
  }

  public boolean isAckFlowControl() {
    return ackFlowControl;
  }

  public void setAckFlowControl(boolean ackFlowControl) {
    this.ackFlowControl = ackFlowControl;
  }

  public int getPendingCount() {
    synchronized (pendingAckQueue) {
      return pendingAckQueue.size();
    }
  }

  public int getLiveSlotCount() {
    synchronized (queueLock) {
      return liveSlots.size();
    }
  }

  private static String nextId() {
    return String.format("%d%d", System.currentTimeMillis(), NEXT_ID_COUNTER.getAndIncrement());
  }

  /**
   * Queues a reliable ordered command to be sent to the robotic arm.
   * @param command The command payload (without ID).
   * @return The generated unique command ID.
   */
  public String addCommand(String command) {
    String id = nextId();
    ArmCommand ac = new ArmCommand(command, id);
    synchronized (pendingAckQueue) {
      pendingAckQueue.addLast(ac);
    }
    synchronized (queueLock) {
      reliableQueue.addLast(ac);
      queueLock.notifyAll();
    }
    return id;
  }

  /**
   * Enqueues a live continuous-control command using latest-wins coalescing
   * per {@code channelKey} (e.g. {@code "SH"}, {@code "SV"}, {@code "CS"}).
   * If a previous live command for the same channel has not yet been sent, it
   * is replaced rather than piling up stale latency.
   *
   * @param channelKey Logical axis or channel identifier.
   * @param command The command payload (without ID).
   * @return The generated unique command ID.
   */
  public String addLiveCommand(String channelKey, String command) {
    String id = nextId();
    ArmCommand ac = new ArmCommand(command, id);
    synchronized (queueLock) {
      liveSlots.put(channelKey, ac);
      queueLock.notifyAll();
    }
    return id;
  }

  /**
   * Flushes all queued commands and immediately sends an emergency {@code STOP}
   * command directly to the arm.
   *
   * @return The command ID of the {@code STOP} command.
   */
  public String sendEmergencyStop() {
    synchronized (queueLock) {
      reliableQueue.clear();
      liveSlots.clear();
    }
    synchronized (pendingAckQueue) {
      pendingAckQueue.clear();
    }
    releaseAllInFlightLatches();

    String id = nextId();
    ArmCommand stopCmd = new ArmCommand("STOP", id);
    SerialCommunicator currentComm = this.comm;
    if (!simulation && currentComm != null && currentComm.isConnected()) {
      currentComm.writeToPort(stopCmd.getMessage() + LF);
      logController(Level.WARNING, LOG_COMMAND_SENT, stopCmd.getMessage());
    }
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

  private void processIncomingFlow() {
    for (; pos < inFlow.length(); pos++) {
      char curr = inFlow.charAt(pos);
      if (curr == LF) {
        if (ignored.length() > 0) {
          String line = ignored.toString();
          SensorRegistry reg = this.sensorRegistry;
          if (reg == null || !reg.parseSerialTelemetry(line)) {
            logController(Level.INFO, INFO_IGNORED_DATA_FROM_ARM, line);
          }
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

  private void removeId(String id) {
    CountDownLatch latch = inFlightLatches.remove(id);
    if (latch != null) {
      latch.countDown();
    }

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
          CountDownLatch skippedLatch = inFlightLatches.remove(s.getId());
          if (skippedLatch != null) {
            skippedLatch.countDown();
          }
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
