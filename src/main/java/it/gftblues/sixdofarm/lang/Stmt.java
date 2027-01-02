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

import java.util.List;

/**
 * Statement AST nodes for Pierin-oh! Script 2.0.
 *
 * @since 2.0
 */
public abstract class Stmt {

  public final int line;

  protected Stmt(int line) {
    this.line = line;
  }

  public static final class VarDecl extends Stmt {
    public final String name;
    public final Expr initializer;
    public final boolean isConst;

    public VarDecl(String name, Expr initializer, boolean isConst, int line) {
      super(line);
      this.name = name;
      this.initializer = initializer;
      this.isConst = isConst;
    }
  }

  public static final class Assign extends Stmt {
    public final String name;
    public final Token.Kind op; // EQ, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ
    public final Expr value;

    public Assign(String name, Token.Kind op, Expr value, int line) {
      super(line);
      this.name = name;
      this.op = op;
      this.value = value;
    }
  }

  public static final class ExprStmt extends Stmt {
    public final Expr expr;

    public ExprStmt(Expr expr, int line) {
      super(line);
      this.expr = expr;
    }
  }

  public static final class Block extends Stmt {
    public final List<Stmt> statements;

    public Block(List<Stmt> statements, int line) {
      super(line);
      this.statements = statements;
    }
  }

  public static final class If extends Stmt {
    public final Expr condition;
    public final Block thenBranch;
    public final Stmt elseBranch; // null, Block, or nested If

    public If(Expr condition, Block thenBranch, Stmt elseBranch, int line) {
      super(line);
      this.condition = condition;
      this.thenBranch = thenBranch;
      this.elseBranch = elseBranch;
    }
  }

  public static final class While extends Stmt {
    public final Expr condition;
    public final Block body;

    public While(Expr condition, Block body, int line) {
      super(line);
      this.condition = condition;
      this.body = body;
    }
  }

  public static final class For extends Stmt {
    public final Stmt init;        // optional
    public final Expr condition;   // optional
    public final Stmt increment;   // optional
    public final Block body;

    public For(Stmt init, Expr condition, Stmt increment, Block body, int line) {
      super(line);
      this.init = init;
      this.condition = condition;
      this.increment = increment;
      this.body = body;
    }
  }

  public static final class ForIn extends Stmt {
    public final String varName;
    public final Expr iterable;
    public final Block body;

    public ForIn(String varName, Expr iterable, Block body, int line) {
      super(line);
      this.varName = varName;
      this.iterable = iterable;
      this.body = body;
    }
  }

  public static final class Repeat extends Stmt {
    public final Expr count;
    public final Block body;

    public Repeat(Expr count, Block body, int line) {
      super(line);
      this.count = count;
      this.body = body;
    }
  }

  public static final class FnDecl extends Stmt {
    public final String name;
    public final List<String> params;
    public final Block body;

    public FnDecl(String name, List<String> params, Block body, int line) {
      super(line);
      this.name = name;
      this.params = params;
      this.body = body;
    }
  }

  public static final class Return extends Stmt {
    public final Expr value; // nullable

    public Return(Expr value, int line) {
      super(line);
      this.value = value;
    }
  }

  public static final class Break extends Stmt {
    public Break(int line) {
      super(line);
    }
  }

  public static final class Continue extends Stmt {
    public Continue(int line) {
      super(line);
    }
  }

  public static final class Watch extends Stmt {
    public final Expr name;
    public final Expr condition;
    public final Block handler;

    public Watch(Expr name, Expr condition, Block handler, int line) {
      super(line);
      this.name = name;
      this.condition = condition;
      this.handler = handler;
    }
  }

  public static final class Unwatch extends Stmt {
    public final Expr name;

    public Unwatch(Expr name, int line) {
      super(line);
      this.name = name;
    }
  }
}
