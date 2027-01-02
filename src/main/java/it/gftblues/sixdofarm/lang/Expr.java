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
 * Expression AST nodes for Pierin-oh! Script 2.0.
 *
 * @since 2.0
 */
public abstract class Expr {

  public final int line;

  protected Expr(int line) {
    this.line = line;
  }

  public static final class Literal extends Expr {
    public final PihoValue value;

    public Literal(PihoValue value, int line) {
      super(line);
      this.value = value;
    }
  }

  public static final class Variable extends Expr {
    public final String name;

    public Variable(String name, int line) {
      super(line);
      this.name = name;
    }
  }

  public static final class ListLiteral extends Expr {
    public final List<Expr> elements;

    public ListLiteral(List<Expr> elements, int line) {
      super(line);
      this.elements = elements;
    }
  }

  public static final class Unary extends Expr {
    public final Token.Kind op;
    public final Expr right;

    public Unary(Token.Kind op, Expr right, int line) {
      super(line);
      this.op = op;
      this.right = right;
    }
  }

  public static final class Binary extends Expr {
    public final Expr left;
    public final Token.Kind op;
    public final Expr right;

    public Binary(Expr left, Token.Kind op, Expr right, int line) {
      super(line);
      this.left = left;
      this.op = op;
      this.right = right;
    }
  }

  public static final class MemberAccess extends Expr {
    public final Expr object;
    public final String member;

    public MemberAccess(Expr object, String member, int line) {
      super(line);
      this.object = object;
      this.member = member;
    }
  }

  public static final class IndexAccess extends Expr {
    public final Expr target;
    public final Expr index;

    public IndexAccess(Expr target, Expr index, int line) {
      super(line);
      this.target = target;
      this.index = index;
    }
  }

  public static final class Call extends Expr {
    public final Expr callee;
    public final List<Expr> args;

    public Call(Expr callee, List<Expr> args, int line) {
      super(line);
      this.callee = callee;
      this.args = args;
    }
  }
}
