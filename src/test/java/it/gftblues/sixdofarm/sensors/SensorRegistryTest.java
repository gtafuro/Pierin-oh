package it.gftblues.sixdofarm.sensors;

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

import it.gftblues.sixdofarm.Dispatcher;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link SensorRegistry} and serial telemetry ingestion via
 * {@link Dispatcher}.
 */
public class SensorRegistryTest {

  @Test
  public void testTelemetryParsingAndDispatcherIntegration() {
    SensorRegistry registry = new SensorRegistry();
    Dispatcher dispatcher = new Dispatcher(null);
    dispatcher.setSimulation(true);
    dispatcher.setSensorRegistry(registry);
    try {
      dispatcher.notifyMessage("SENSOR distance=0.145\nSENSOR limit_base=true\n");

      assertTrue(registry.exists("distance"));
      assertEquals(0.145d, registry.readOrDefault("distance", -1.0d), 1e-6);
      assertEquals(1.0d, registry.readOrDefault("limit_base", 0.0d), 1e-6);
      assertFalse(registry.parseSerialTelemetry("NOT A SENSOR LINE"));
    } finally {
      dispatcher.shutdown();
    }
  }

  @Test
  public void testSnapshotIsolatesDryRunMutations() {
    SensorRegistry live = new SensorRegistry();
    live.set("temp", 22.5);

    SensorRegistry snap = live.snapshot();
    snap.set("temp", 99.0);
    assertEquals(22.5, live.readOrDefault("temp", 0.0), 1e-6);
    assertEquals(99.0, snap.readOrDefault("temp", 0.0), 1e-6);
  }
}
