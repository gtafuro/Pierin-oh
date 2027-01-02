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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tokenizer for Pierin-oh! Script 2.0 ({@code .piho}).
 *
 * @since 2.0
 */
public final class Lexer {

  private static final Map<String, Token.Kind> KEYWORDS = new HashMap<>();

  static {
    KEYWORDS.put("let", Token.Kind.LET);
    KEYWORDS.put("const", Token.Kind.CONST);
    KEYWORDS.put("fn", Token.Kind.FN);
    KEYWORDS.put("return", Token.Kind.RETURN);
    KEYWORDS.put("if", Token.Kind.IF);
    KEYWORDS.put("else", Token.Kind.ELSE);
    KEYWORDS.put("while", Token.Kind.WHILE);
    KEYWORDS.put("for", Token.Kind.FOR);
    KEYWORDS.put("in", Token.Kind.IN);
    KEYWORDS.put("repeat", Token.Kind.REPEAT);
    KEYWORDS.put("break", Token.Kind.BREAK);
    KEYWORDS.put("continue", Token.Kind.CONTINUE);
    KEYWORDS.put("watch", Token.Kind.WATCH);
    KEYWORDS.put("when", Token.Kind.WHEN);
    KEYWORDS.put("unwatch", Token.Kind.UNWATCH);
    KEYWORDS.put("true", Token.Kind.TRUE);
    KEYWORDS.put("false", Token.Kind.FALSE);
    KEYWORDS.put("null", Token.Kind.NULL);
    KEYWORDS.put("and", Token.Kind.AND_AND);
    KEYWORDS.put("or", Token.Kind.OR_OR);
    KEYWORDS.put("not", Token.Kind.BANG);
  }

  private final String src;
  private final List<Token> tokens = new ArrayList<>();
  private int start = 0;
  private int current = 0;
  private int line = 1;

  public Lexer(String src) {
    this.src = src != null ? src : "";
  }

  public List<Token> tokenize() {
    while (!isAtEnd()) {
      start = current;
      scanToken();
    }
    tokens.add(new Token(Token.Kind.EOF, "", null, line));
    return tokens;
  }

  private void scanToken() {
    char c = advance();
    switch (c) {
      case ' ':
      case '\r':
      case '\t':
        break;
      case '\n':
        tokens.add(new Token(Token.Kind.NEWLINE, "\n", null, line));
        line++;
        break;
      case '(': add(Token.Kind.LPAREN); break;
      case ')': add(Token.Kind.RPAREN); break;
      case '{': add(Token.Kind.LBRACE); break;
      case '}': add(Token.Kind.RBRACE); break;
      case '[': add(Token.Kind.LBRACKET); break;
      case ']': add(Token.Kind.RBRACKET); break;
      case ',': add(Token.Kind.COMMA); break;
      case '.': add(Token.Kind.DOT); break;
      case ';': add(Token.Kind.SEMICOLON); break;
      case '%': add(Token.Kind.PERCENT); break;
      case '+': add(match('=') ? Token.Kind.PLUS_EQ : Token.Kind.PLUS); break;
      case '-': add(match('=') ? Token.Kind.MINUS_EQ : Token.Kind.MINUS); break;
      case '*': add(match('=') ? Token.Kind.STAR_EQ : Token.Kind.STAR); break;
      case '!': add(match('=') ? Token.Kind.BANG_EQ : Token.Kind.BANG); break;
      case '=': add(match('=') ? Token.Kind.EQ_EQ : Token.Kind.EQ); break;
      case '<': add(match('=') ? Token.Kind.LT_EQ : Token.Kind.LT); break;
      case '>': add(match('=') ? Token.Kind.GT_EQ : Token.Kind.GT); break;
      case '&':
        if (match('&')) {
          add(Token.Kind.AND_AND);
        } else {
          throw new PihoException(line, "Unexpected '&' (did you mean '&&' or 'and'?)");
        }
        break;
      case '|':
        if (match('|')) {
          add(Token.Kind.OR_OR);
        } else {
          throw new PihoException(line, "Unexpected '|' (did you mean '||' or 'or'?)");
        }
        break;
      case '#':
        skipLineComment();
        break;
      case '/':
        if (match('/')) {
          skipLineComment();
        } else if (match('*')) {
          skipBlockComment();
        } else if (match('=')) {
          add(Token.Kind.SLASH_EQ);
        } else {
          add(Token.Kind.SLASH);
        }
        break;
      case '"':
        scanString();
        break;
      default:
        if (isDigit(c)) {
          scanNumber();
        } else if (isIdentStart(c)) {
          scanIdentifier();
        } else {
          throw new PihoException(line, "Unexpected character '" + c + "'");
        }
        break;
    }
  }

  private void skipLineComment() {
    while (!isAtEnd() && peek() != '\n') {
      advance();
    }
  }

  private void skipBlockComment() {
    int startLine = line;
    while (!isAtEnd()) {
      if (peek() == '*' && peekNext() == '/') {
        advance();
        advance();
        return;
      }
      if (peek() == '\n') {
        line++;
      }
      advance();
    }
    throw new PihoException(startLine, "Unterminated block comment");
  }

  private void scanString() {
    int startLine = line;
    StringBuilder sb = new StringBuilder();
    while (!isAtEnd() && peek() != '"') {
      char ch = advance();
      if (ch == '\n') {
        throw new PihoException(startLine, "Unterminated string literal");
      }
      if (ch == '\\' && !isAtEnd()) {
        char esc = advance();
        switch (esc) {
          case 'n': sb.append('\n'); break;
          case 't': sb.append('\t'); break;
          case '"': sb.append('"'); break;
          case '\\': sb.append('\\'); break;
          default: sb.append(esc); break;
        }
      } else {
        sb.append(ch);
      }
    }
    if (isAtEnd()) {
      throw new PihoException(startLine, "Unterminated string literal");
    }
    advance(); // closing '"'
    tokens.add(new Token(Token.Kind.STRING, src.substring(start, current), sb.toString(), line));
  }

  private void scanNumber() {
    while (isDigit(peek())) {
      advance();
    }
    if (peek() == '.' && isDigit(peekNext())) {
      advance();
      while (isDigit(peek())) {
        advance();
      }
    }
    String raw = src.substring(start, current);
    tokens.add(new Token(Token.Kind.NUMBER, raw, Double.parseDouble(raw), line));
  }

  private void scanIdentifier() {
    while (isIdentPart(peek())) {
      advance();
    }
    String text = src.substring(start, current);
    Token.Kind kind = KEYWORDS.getOrDefault(text, Token.Kind.IDENT);
    Object literal = null;
    if (kind == Token.Kind.TRUE) {
      literal = Boolean.TRUE;
    } else if (kind == Token.Kind.FALSE) {
      literal = Boolean.FALSE;
    }
    tokens.add(new Token(kind, text, literal, line));
  }

  private boolean isAtEnd() {
    return current >= src.length();
  }

  private char advance() {
    return src.charAt(current++);
  }

  private boolean match(char expected) {
    if (isAtEnd() || src.charAt(current) != expected) {
      return false;
    }
    current++;
    return true;
  }

  private char peek() {
    return isAtEnd() ? '\0' : src.charAt(current);
  }

  private char peekNext() {
    return (current + 1 >= src.length()) ? '\0' : src.charAt(current + 1);
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  private static boolean isIdentStart(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
  }

  private static boolean isIdentPart(char c) {
    return isIdentStart(c) || isDigit(c);
  }

  private void add(Token.Kind kind) {
    tokens.add(new Token(kind, src.substring(start, current), null, line));
  }
}
