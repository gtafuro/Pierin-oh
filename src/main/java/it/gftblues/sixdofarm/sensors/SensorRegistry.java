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

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleSupplier;

/**
 * Thread-safe registry of live and virtual sensor values accessible to
 * Pierin-oh! scripts ({@code sensor.read(...)}, {@code wait_until(...)},
 * {@code watch ... when (...)}).
 *
 * <p>Sensors can be fed from multiple sources without changing script code:</p>
 * <ul>
 *   <li>Hardware telemetry arriving over serial ({@code SENSOR name=value})</li>
 *   <li>Built-in host sensors (e.g. webcam {@code face_detected}, {@code face_x}, {@code face_y})</li>
 *   <li>Custom Java {@link DoubleSupplier} providers registered at runtime</li>
 *   <li>Simulated values set via {@code sensor.set(name, value)} for testing/simulation</li>
 * </ul>
 *
 * @since 2.0
 */
public class SensorRegistry {

  private final Map<String, Double> values = new ConcurrentHashMap<>();
  private final Map<String, DoubleSupplier> providers = new ConcurrentHashMap<>();

  private static String normalize(String name) {
    if (name == null) {
      return "";
    }
    return name.trim().toLowerCase(Locale.ROOT);
  }

  /**
   * Registers a dynamic sensor provider evaluated on each read.
   */
  public void registerProvider(String name, DoubleSupplier provider) {
    String key = normalize(name);
    if (!key.isEmpty() && provider != null) {
      providers.put(key, provider);
    }
  }

  /**
   * Updates (or creates) a sensor reading.
   */
  public void set(String name, double value) {
    String key = normalize(name);
    if (!key.isEmpty()) {
      values.put(key, value);
    }
  }

  /**
   * Removes a stored sensor reading.
   */
  public void remove(String name) {
    String key = normalize(name);
    if (!key.isEmpty()) {
      values.remove(key);
      providers.remove(key);
    }
  }

  /**
   * Returns {@code true} if a sensor value or provider is registered.
   */
  public boolean exists(String name) {
    String key = normalize(name);
    return values.containsKey(key) || providers.containsKey(key);
  }

  /**
   * Reads the current sensor value, preferring a live value if present or
   * querying a dynamic provider.
   */
  public OptionalDouble read(String name) {
    String key = normalize(name);
    DoubleSupplier provider = providers.get(key);
    if (provider != null) {
      return OptionalDouble.of(provider.getAsDouble());
    }
    Double val = values.get(key);
    return val != null ? OptionalDouble.of(val) : OptionalDouble.empty();
  }

  /**
   * Reads a sensor value or returns {@code defaultValue} if unavailable.
   */
  public double readOrDefault(String name, double defaultValue) {
    return read(name).orElse(defaultValue);
  }

  /**
   * Creates an isolated snapshot copy (used by dry-run verification so
   * simulated {@code sensor.set(...)} calls do not mutate live state).
   */
  public SensorRegistry snapshot() {
    SensorRegistry copy = new SensorRegistry();
    for (Map.Entry<String, Double> entry : values.entrySet()) {
      copy.values.put(entry.getKey(), entry.getValue());
    }
    for (Map.Entry<String, DoubleSupplier> entry : providers.entrySet()) {
      copy.values.put(entry.getKey(), entry.getValue().getAsDouble());
    }
    return copy;
  }

  /**
   * Returns an immutable snapshot of all current sensor readings.
   */
  public Map<String, Double> getAllReadings() {
    Map<String, Double> out = new HashMap<>(values);
    for (Map.Entry<String, DoubleSupplier> entry : providers.entrySet()) {
      out.put(entry.getKey(), entry.getValue().getAsDouble());
    }
    return Collections.unmodifiableMap(out);
  }

  /**
   * Parses a serial telemetry line of the form {@code SENSOR <name>=<value>}
   * and stores it if valid.
   *
   * @param line Raw line received from Arduino.
   * @return {@code true} if the line was a valid sensor telemetry frame.
   */
  public boolean parseSerialTelemetry(String line) {
    if (line == null) {
      return false;
    }
    String trimmed = line.trim();
    if (!trimmed.startsWith("SENSOR ")) {
      return false;
    }
    String body = trimmed.substring("SENSOR ".length()).trim();
    int eq = body.indexOf('=');
    if (eq <= 0 || eq >= body.length() - 1) {
      return false;
    }
    String name = body.substring(0, eq).trim();
    String rawVal = body.substring(eq + 1).trim();
    if (name.isEmpty()) {
      return false;
    }
    try {
      double parsed;
      if ("true".equalsIgnoreCase(rawVal)) {
        parsed = 1.0d;
      } else if ("false".equalsIgnoreCase(rawVal)) {
        parsed = 0.0d;
      } else {
        parsed = Double.parseDouble(rawVal);
      }
      set(name, parsed);
      return true;
    } catch (NumberFormatException ex) {
      return false;
    }
  }
}
