package it.gftblues.sixdofarm.lang;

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

/**
 * Exception raised on lexical, syntax, validation, or runtime errors in
 * Pierin-oh! Script 2.0 ({@code .piho}) programs, always carrying a 1-based
 * source line number.
 *
 * @since 2.0
 */
public class PihoException extends RuntimeException {

  private final int line;

  public PihoException(int line, String message) {
    super(line > 0 ? ("Line " + line + ": " + message) : message);
    this.line = line;
  }

  public int getLine() {
    return line;
  }
}
