package it.gftblues.utils;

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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilities for file operations.
 * 
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class FileUtils {

  /**
   * Gets the extension of the {@code file}.
   * @param file The file from which to extract the extension.
   * @return The file extension, or {@code null} if none.
   */
  public static String getExtension(File file) {
    String ext = null;
    if (file != null) {
      String filename = file.getName();
      int i = filename.lastIndexOf('.');
      if (i > 0 && i < filename.length() - 1) {
        ext = filename.substring(i + 1);
      }
    }
    return ext;
  }

  /**
   * Gets all system environment variables keyed in lowercase.
   * @return A Map with all system environment variables.
   */
  private static Map<String, String> getEnv() {
    Map<String, String> fromEnv = System.getenv();
    Map<String, String> toReturn = new HashMap<>();
    for (Map.Entry<String, String> entry : fromEnv.entrySet()) {
      toReturn.put(entry.getKey().toLowerCase(), entry.getValue());
    }
    return toReturn;
  }

  /**
   * Expands environment variables formatted as {@code %VAR%} in a pathname.
   * @param filename The pathname.
   * @return An expanded pathname.
   */
  public static String expandFileName(String filename) {
    if (filename == null) {
      return null;
    }
    Pattern p = Pattern.compile("%([^%]*)%");
    Matcher m = p.matcher(filename);
    Map<String, String> env = getEnv();
    while (m.find()) {
      String var = m.group(1);
      String value = env.get(var.toLowerCase());
      if (value != null) {
        filename = filename.replaceAll("%" + Pattern.quote(var) + "%",
                Matcher.quoteReplacement(value));
      } else {
        return filename;
      }
      m = p.matcher(filename);
    }
    return filename;
  }

  /**
   * Extracts a native library resource from the classpath/JAR to a temporary
   * file and loads it with {@link System#load(String)}.
   *
   * @param name the resource path of the library (e.g. {@code /lib/libjinput-linux64.so}).
   * @throws IOException if the resource cannot be found or extracted.
   */
  public static void loadJarDll(String name) throws IOException {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Library resource path must not be blank.");
    }
    String baseName = new File(name).getName();
    int dotIndex = baseName.lastIndexOf('.');
    String prefix = dotIndex > 0 ? baseName.substring(0, dotIndex) : baseName;
    String suffix = dotIndex > 0 ? baseName.substring(dotIndex) : ".lib";
    if (prefix.length() < 3) {
      prefix = prefix + "lib";
    }

    File temp;
    try (InputStream in = FileUtils.class.getResourceAsStream(name)) {
      if (in == null) {
        throw new FileNotFoundException("Native library resource not found: " + name);
      }
      temp = File.createTempFile(prefix + "-", suffix);
      temp.deleteOnExit();
      byte[] buffer = new byte[4096];
      int read;
      try (FileOutputStream fos = new FileOutputStream(temp)) {
        while ((read = in.read(buffer)) != -1) {
          fos.write(buffer, 0, read);
        }
      }
    }
    System.load(temp.getAbsolutePath());
  }
}
