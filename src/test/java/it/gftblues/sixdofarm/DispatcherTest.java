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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link Dispatcher}.
 */
public class DispatcherTest {

  private Dispatcher dispatcher;

  @BeforeEach
  public void setUp() {
    dispatcher = new Dispatcher(null);
    dispatcher.setSimulation(true);
    dispatcher.setTimeBetweenCommands(0);
  }

  @AfterEach
  public void tearDown() {
    dispatcher.shutdown();
  }

  @Test
  public void testAckOnFirstLineRemovesCommand() {
    String id = dispatcher.addCommand("SV10");
    assertEquals(1, dispatcher.getPendingCount());

    dispatcher.notifyMessage("ACK [" + id + "]\n");
    assertEquals(0, dispatcher.getPendingCount());
  }

  @Test
  public void testChunkedAckAndCrlfHandling() {
    String id = dispatcher.addCommand("EV45");
    assertEquals(1, dispatcher.getPendingCount());

    dispatcher.notifyMessage("debug line\r\nAC");
    dispatcher.notifyMessage("K [");
    dispatcher.notifyMessage(id);
    dispatcher.notifyMessage("]\r\n");

    assertEquals(0, dispatcher.getPendingCount());
  }

  @Test
  public void testSkippedCommandCleanedWhenLaterAckArrives() {
    dispatcher.addCommand("SH10");
    String id2 = dispatcher.addCommand("SV20");
    String id3 = dispatcher.addCommand("EV30");
    assertEquals(3, dispatcher.getPendingCount());

    // Only ACK for id2 arrives -> id1 is treated as skipped/unexecuted, id3 remains pending
    dispatcher.notifyMessage("ACK [" + id2 + "]\n");
    assertEquals(1, dispatcher.getPendingCount());

    dispatcher.notifyMessage("ACK [" + id3 + "]\n");
    assertEquals(0, dispatcher.getPendingCount());
  }

  @Test
  public void testCorruptedAckRecoversOnNextValidAck() {
    String id = dispatcher.addCommand("CO");
    dispatcher.notifyMessage("ACK [12x4]\n");
    assertEquals(1, dispatcher.getPendingCount());

    dispatcher.notifyMessage("ACK [" + id + "]\n");
    assertEquals(0, dispatcher.getPendingCount());
  }

  @Test
  public void testNotifyErrorDoesNotThrow() {
    assertDoesNotThrow(() -> dispatcher.notifyError("ERROR_NOT_YET_CONNECTED"));
  }

  @Test
  public void testEmergencyStopFlushesPendingQueue() {
    dispatcher.addCommand("SH10");
    dispatcher.addCommand("SV20");
    assertEquals(2, dispatcher.getPendingCount());

    dispatcher.sendEmergencyStop();
    assertEquals(0, dispatcher.getPendingCount());
  }

  @Test
  public void testLiveCoalescingDoesNotThrowAndAcceptsLatestTarget() {
    String id1 = dispatcher.addLiveCommand("SH", "SH10");
    String id2 = dispatcher.addLiveCommand("SH", "SH25");
    assertNotEquals(id1, id2);
  }
}
