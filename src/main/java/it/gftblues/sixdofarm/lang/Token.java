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
 * Lexical token for Pierin-oh! Script 2.0.
 *
 * @since 2.0
 */
public final class Token {

  public enum Kind {
    // Punctuation
    LPAREN, RPAREN, LBRACE, RBRACE, LBRACKET, RBRACKET,
    COMMA, DOT, SEMICOLON, NEWLINE,

    // Operators
    PLUS, MINUS, STAR, SLASH, PERCENT,
    PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ,
    BANG, BANG_EQ, EQ, EQ_EQ,
    LT, LT_EQ, GT, GT_EQ,
    AND_AND, OR_OR,

    // Literals & identifiers
    IDENT, NUMBER, STRING,

    // Keywords
    LET, CONST, FN, RETURN,
    IF, ELSE, WHILE, FOR, IN, REPEAT, BREAK, CONTINUE,
    WATCH, WHEN, UNWATCH,
    TRUE, FALSE, NULL,

    EOF
  }

  public final Kind kind;
  public final String lexeme;
  public final Object literal;
  public final int line;

  public Token(Kind kind, String lexeme, Object literal, int line) {
    this.kind = kind;
    this.lexeme = lexeme;
    this.literal = literal;
    this.line = line;
  }

  @Override
  public String toString() {
    return kind + "(" + lexeme + ")@" + line;
  }
}
