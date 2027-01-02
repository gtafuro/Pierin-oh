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
import java.util.List;

/**
 * Recursive-descent parser for Pierin-oh! Script 2.0 ({@code .piho}).
 *
 * @since 2.0
 */
public final class Parser {

  private final List<Token> tokens;
  private int current = 0;

  public Parser(List<Token> tokens) {
    this.tokens = tokens;
  }

  public static List<Stmt> parse(String source) {
    List<Token> tokens = new Lexer(source).tokenize();
    return new Parser(tokens).parseProgram();
  }

  public List<Stmt> parseProgram() {
    List<Stmt> statements = new ArrayList<>();
    skipSeparators();
    while (!isAtEnd()) {
      statements.add(parseStatement());
      skipSeparators();
    }
    return statements;
  }

  private Stmt parseStatement() {
    Token tok = peek();
    switch (tok.kind) {
      case LET:
        return parseVarDecl(false);
      case CONST:
        return parseVarDecl(true);
      case FN:
        return parseFnDecl();
      case IF:
        return parseIf();
      case WHILE:
        return parseWhile();
      case FOR:
        return parseFor();
      case REPEAT:
        return parseRepeat();
      case RETURN:
        return parseReturn();
      case BREAK:
        advance();
        return new Stmt.Break(tok.line);
      case CONTINUE:
        advance();
        return new Stmt.Continue(tok.line);
      case WATCH:
        return parseWatch();
      case UNWATCH:
        return parseUnwatch();
      case LBRACE:
        return parseBlock();
      default:
        return parseAssignOrExprStmt();
    }
  }

  private Stmt parseVarDecl(boolean isConst) {
    Token kw = advance();
    Token name = consume(Token.Kind.IDENT, "Expected variable name after '" + kw.lexeme + "'");
    consume(Token.Kind.EQ, "Expected '=' after variable name '" + name.lexeme + "'");
    Expr init = parseExpression();
    return new Stmt.VarDecl(name.lexeme, init, isConst, kw.line);
  }

  private Stmt parseFnDecl() {
    Token kw = advance();
    Token name = consume(Token.Kind.IDENT, "Expected function name after 'fn'");
    consume(Token.Kind.LPAREN, "Expected '(' after function name '" + name.lexeme + "'");
    skipNewlines();
    List<String> params = new ArrayList<>();
    if (!check(Token.Kind.RPAREN)) {
      do {
        skipNewlines();
        Token param = consume(Token.Kind.IDENT, "Expected parameter name");
        params.add(param.lexeme);
        skipNewlines();
      } while (match(Token.Kind.COMMA));
    }
    consume(Token.Kind.RPAREN, "Expected ')' after parameter list");
    skipNewlines();
    Stmt.Block body = parseBlock();
    return new Stmt.FnDecl(name.lexeme, params, body, kw.line);
  }

  private Stmt parseIf() {
    Token kw = advance();
    Expr cond = parseCondition();
    skipNewlines();
    Stmt.Block thenBranch = parseBlock();
    Stmt elseBranch = null;
    int saved = current;
    skipNewlines();
    if (match(Token.Kind.ELSE)) {
      skipNewlines();
      if (check(Token.Kind.IF)) {
        elseBranch = parseIf();
      } else {
        elseBranch = parseBlock();
      }
    } else {
      current = saved;
    }
    return new Stmt.If(cond, thenBranch, elseBranch, kw.line);
  }

  private Stmt parseWhile() {
    Token kw = advance();
    Expr cond = parseCondition();
    skipNewlines();
    Stmt.Block body = parseBlock();
    return new Stmt.While(cond, body, kw.line);
  }

  private Stmt parseRepeat() {
    Token kw = advance();
    Expr count = parseCondition();
    skipNewlines();
    Stmt.Block body = parseBlock();
    return new Stmt.Repeat(count, body, kw.line);
  }

  private Stmt parseFor() {
    Token kw = advance();
    boolean hasParen = match(Token.Kind.LPAREN);
    skipNewlines();

    // Check for `for (let x in iterable)` or `for x in iterable`
    int checkpoint = current;
    boolean sawLet = match(Token.Kind.LET);
    if (check(Token.Kind.IDENT) && checkNext(Token.Kind.IN)) {
      Token varName = advance();
      advance(); // consume 'in'
      Expr iterable = parseExpression();
      if (hasParen) {
        skipNewlines();
        consume(Token.Kind.RPAREN, "Expected ')' after for-in clause");
      }
      skipNewlines();
      Stmt.Block body = parseBlock();
      return new Stmt.ForIn(varName.lexeme, iterable, body, kw.line);
    }
    // Rewind for C-style `for (init; cond; inc)`
    current = checkpoint;
    if (!hasParen) {
      throw new PihoException(kw.line, "Expected '(' for C-style for loop or 'in' for for-in loop");
    }

    Stmt init = null;
    if (!check(Token.Kind.SEMICOLON)) {
      if (check(Token.Kind.LET)) {
        init = parseVarDecl(false);
      } else {
        init = parseAssignOrExprStmt();
      }
    }
    consume(Token.Kind.SEMICOLON, "Expected ';' after for-loop initializer");
    skipNewlines();

    Expr cond = null;
    if (!check(Token.Kind.SEMICOLON)) {
      cond = parseExpression();
    }
    consume(Token.Kind.SEMICOLON, "Expected ';' after for-loop condition");
    skipNewlines();

    Stmt inc = null;
    if (!check(Token.Kind.RPAREN)) {
      inc = parseAssignOrExprStmt();
    }
    skipNewlines();
    consume(Token.Kind.RPAREN, "Expected ')' after for-loop clauses");
    skipNewlines();
    Stmt.Block body = parseBlock();
    return new Stmt.For(init, cond, inc, body, kw.line);
  }

  private Stmt parseReturn() {
    Token kw = advance();
    Expr value = null;
    if (!check(Token.Kind.NEWLINE) && !check(Token.Kind.SEMICOLON)
            && !check(Token.Kind.RBRACE) && !isAtEnd()) {
      value = parseExpression();
    }
    return new Stmt.Return(value, kw.line);
  }

  private Stmt parseWatch() {
    Token kw = advance();
    Expr name = parseExpression();
    skipNewlines();
    consume(Token.Kind.WHEN, "Expected 'when' in watch statement");
    Expr condition = parseCondition();
    skipNewlines();
    Stmt.Block handler = parseBlock();
    return new Stmt.Watch(name, condition, handler, kw.line);
  }

  private Stmt parseUnwatch() {
    Token kw = advance();
    Expr name = parseExpression();
    return new Stmt.Unwatch(name, kw.line);
  }

  private Stmt.Block parseBlock() {
    Token open = consume(Token.Kind.LBRACE, "Expected '{' to start block");
    List<Stmt> stmts = new ArrayList<>();
    skipSeparators();
    while (!check(Token.Kind.RBRACE) && !isAtEnd()) {
      stmts.add(parseStatement());
      skipSeparators();
    }
    consume(Token.Kind.RBRACE, "Expected '}' to close block started on line " + open.line);
    return new Stmt.Block(stmts, open.line);
  }

  private Stmt parseAssignOrExprStmt() {
    if (check(Token.Kind.IDENT) && isAssignOp(peekNext().kind)) {
      Token name = advance();
      Token op = advance();
      Expr value = parseExpression();
      return new Stmt.Assign(name.lexeme, op.kind, value, name.line);
    }
    Expr expr = parseExpression();
    return new Stmt.ExprStmt(expr, expr.line);
  }

  private Expr parseCondition() {
    if (match(Token.Kind.LPAREN)) {
      skipNewlines();
      Expr expr = parseExpression();
      skipNewlines();
      consume(Token.Kind.RPAREN, "Expected ')' after condition");
      return expr;
    }
    return parseExpression();
  }

  private Expr parseExpression() {
    return parseOr();
  }

  private Expr parseOr() {
    Expr expr = parseAnd();
    while (match(Token.Kind.OR_OR)) {
      Token op = previous();
      Expr right = parseAnd();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseAnd() {
    Expr expr = parseEquality();
    while (match(Token.Kind.AND_AND)) {
      Token op = previous();
      Expr right = parseEquality();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseEquality() {
    Expr expr = parseComparison();
    while (match(Token.Kind.EQ_EQ, Token.Kind.BANG_EQ)) {
      Token op = previous();
      Expr right = parseComparison();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseComparison() {
    Expr expr = parseTerm();
    while (match(Token.Kind.LT, Token.Kind.LT_EQ, Token.Kind.GT, Token.Kind.GT_EQ)) {
      Token op = previous();
      Expr right = parseTerm();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseTerm() {
    Expr expr = parseFactor();
    while (match(Token.Kind.PLUS, Token.Kind.MINUS)) {
      Token op = previous();
      Expr right = parseFactor();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseFactor() {
    Expr expr = parseUnary();
    while (match(Token.Kind.STAR, Token.Kind.SLASH, Token.Kind.PERCENT)) {
      Token op = previous();
      Expr right = parseUnary();
      expr = new Expr.Binary(expr, op.kind, right, op.line);
    }
    return expr;
  }

  private Expr parseUnary() {
    if (match(Token.Kind.MINUS, Token.Kind.BANG)) {
      Token op = previous();
      Expr right = parseUnary();
      return new Expr.Unary(op.kind, right, op.line);
    }
    return parsePostfix();
  }

  private Expr parsePostfix() {
    Expr expr = parsePrimary();
    while (true) {
      if (match(Token.Kind.DOT)) {
        Token member = consume(Token.Kind.IDENT, "Expected property or method name after '.'");
        expr = new Expr.MemberAccess(expr, member.lexeme, member.line);
      } else if (match(Token.Kind.LPAREN)) {
        int callLine = previous().line;
        skipNewlines();
        List<Expr> args = new ArrayList<>();
        if (!check(Token.Kind.RPAREN)) {
          do {
            skipNewlines();
            args.add(parseExpression());
            skipNewlines();
          } while (match(Token.Kind.COMMA));
        }
        consume(Token.Kind.RPAREN, "Expected ')' after arguments");
        expr = new Expr.Call(expr, args, callLine);
      } else if (match(Token.Kind.LBRACKET)) {
        int idxLine = previous().line;
        skipNewlines();
        Expr index = parseExpression();
        skipNewlines();
        consume(Token.Kind.RBRACKET, "Expected ']' after index");
        expr = new Expr.IndexAccess(expr, index, idxLine);
      } else {
        break;
      }
    }
    return expr;
  }

  private Expr parsePrimary() {
    Token tok = peek();
    switch (tok.kind) {
      case NUMBER:
        advance();
        return new Expr.Literal(PihoValue.number((Double) tok.literal), tok.line);
      case STRING:
        advance();
        return new Expr.Literal(PihoValue.string((String) tok.literal), tok.line);
      case TRUE:
        advance();
        return new Expr.Literal(PihoValue.TRUE, tok.line);
      case FALSE:
        advance();
        return new Expr.Literal(PihoValue.FALSE, tok.line);
      case NULL:
        advance();
        return new Expr.Literal(PihoValue.NULL, tok.line);
      case IDENT:
        advance();
        return new Expr.Variable(tok.lexeme, tok.line);
      case LPAREN: {
        advance();
        skipNewlines();
        Expr inner = parseExpression();
        skipNewlines();
        consume(Token.Kind.RPAREN, "Expected ')' after expression");
        return inner;
      }
      case LBRACKET: {
        advance();
        skipNewlines();
        List<Expr> elements = new ArrayList<>();
        if (!check(Token.Kind.RBRACKET)) {
          do {
            skipNewlines();
            if (check(Token.Kind.RBRACKET)) {
              break; // allow trailing comma
            }
            elements.add(parseExpression());
            skipNewlines();
          } while (match(Token.Kind.COMMA));
        }
        consume(Token.Kind.RBRACKET, "Expected ']' after list literal");
        return new Expr.ListLiteral(elements, tok.line);
      }
      default:
        throw new PihoException(tok.line, "Unexpected token '" + tok.lexeme + "'");
    }
  }

  private static boolean isAssignOp(Token.Kind kind) {
    return kind == Token.Kind.EQ
            || kind == Token.Kind.PLUS_EQ
            || kind == Token.Kind.MINUS_EQ
            || kind == Token.Kind.STAR_EQ
            || kind == Token.Kind.SLASH_EQ;
  }

  private void skipSeparators() {
    while (match(Token.Kind.NEWLINE, Token.Kind.SEMICOLON)) {
      // skip
    }
  }

  private void skipNewlines() {
    while (match(Token.Kind.NEWLINE)) {
      // skip
    }
  }

  private boolean match(Token.Kind... kinds) {
    for (Token.Kind k : kinds) {
      if (check(k)) {
        advance();
        return true;
      }
    }
    return false;
  }

  private Token consume(Token.Kind expected, String message) {
    if (check(expected)) {
      return advance();
    }
    Token got = peek();
    throw new PihoException(got.line, message + " (found '" + got.lexeme + "')");
  }

  private boolean check(Token.Kind kind) {
    return peek().kind == kind;
  }

  private boolean checkNext(Token.Kind kind) {
    return peekNext().kind == kind;
  }

  private Token advance() {
    if (!isAtEnd()) {
      current++;
    }
    return previous();
  }

  private boolean isAtEnd() {
    return peek().kind == Token.Kind.EOF;
  }

  private Token peek() {
    return tokens.get(current);
  }

  private Token peekNext() {
    return (current + 1 < tokens.size()) ? tokens.get(current + 1) : tokens.get(tokens.size() - 1);
  }

  private Token previous() {
    return tokens.get(current - 1);
  }
}
