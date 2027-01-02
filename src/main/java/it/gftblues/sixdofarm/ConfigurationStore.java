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

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistence service for {@link SixDOFArmConfiguration} using plain UTF-8
 * {@link Properties} files.
 *
 * @since 1.1
 */
public class ConfigurationStore {

  private static final Logger LOGGER = Logger.getLogger(ConfigurationStore.class.getName());

  private final Path configPath;

  public ConfigurationStore(Path configPath) {
    this.configPath = configPath;
  }

  public Path getConfigPath() {
    return configPath;
  }

  /**
   * Loads configuration from disk, returning defaults if the file does not
   * exist or cannot be read.
   *
   * @return Loaded or default configuration.
   */
  public SixDOFArmConfiguration load() {
    if (configPath == null || !Files.exists(configPath)) {
      return new SixDOFArmConfiguration();
    }
    Properties props = new Properties();
    try (BufferedReader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
      props.load(reader);
      return SixDOFArmConfiguration.fromProperties(props);
    } catch (IOException ex) {
      LOGGER.log(Level.WARNING, "Unable to read configuration file " + configPath + ", using defaults", ex);
      return new SixDOFArmConfiguration();
    }
  }

  /**
   * Saves configuration to disk in UTF-8 Java properties format.
   *
   * @param config Configuration to save.
   * @throws IOException if writing fails.
   */
  public void save(SixDOFArmConfiguration config) throws IOException {
    if (configPath == null || config == null) {
      return;
    }
    Path parent = configPath.getParent();
    if (parent != null && !Files.exists(parent)) {
      Files.createDirectories(parent);
    }
    Properties props = config.toProperties();
    try (BufferedWriter writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
      props.store(writer, "Pierin-oh! configuration");
    }
  }
}
