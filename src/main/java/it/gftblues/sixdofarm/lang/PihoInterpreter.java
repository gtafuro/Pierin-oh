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

import it.gftblues.sixdofarm.ArmPose;
import it.gftblues.sixdofarm.InverseKinematics;
import it.gftblues.sixdofarm.joints.Clamp;
import it.gftblues.sixdofarm.sensors.SensorRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Tree-walking interpreter for Pierin-oh! Script 2.0 ({@code .piho}).
 *
 * <p>Supports variables ({@code let}/{@code const}), lists, {@code vec3},
 * {@code pose}, {@code if}/{@code else}, {@code while}, {@code for},
 * {@code for..in}, {@code repeat}, {@code break}/{@code continue}, lexical
 * functions ({@code fn}/{@code return}), {@code arm.*}, {@code sensor.*},
 * {@code wait}, {@code wait_until}, and reactive {@code watch ... when} hooks
 * with infinite-loop and recursion-depth guards.</p>
 *
 * @since 2.0
 */
public final class PihoInterpreter {

  public static final int DEFAULT_MAX_STEPS = 50_000;
  public static final int DEFAULT_MAX_CALL_DEPTH = 64;
  private static final long POLL_SLICE_MS = 20L;

  private static final class BreakSignal extends RuntimeException {
    BreakSignal() { super(null, null, false, false); }
  }

  private static final class ContinueSignal extends RuntimeException {
    ContinueSignal() { super(null, null, false, false); }
  }

  private static final class ReturnSignal extends RuntimeException {
    final PihoValue value;
    ReturnSignal(PihoValue value) {
      super(null, null, false, false);
      this.value = value != null ? value : PihoValue.NULL;
    }
  }

  private static final class AbortedSignal extends RuntimeException {
    AbortedSignal() { super("Execution aborted"); }
  }

  private static final class Binding {
    PihoValue value;
    final boolean isConst;

    Binding(PihoValue value, boolean isConst) {
      this.value = value;
      this.isConst = isConst;
    }
  }

  private static final class Environment {
    final Environment parent;
    final Map<String, Binding> bindings = new HashMap<>();

    Environment(Environment parent) {
      this.parent = parent;
    }

    void define(String name, PihoValue value, boolean isConst, int line) {
      if (bindings.containsKey(name)) {
        throw new PihoException(line, "Variable '" + name + "' is already declared in this scope");
      }
      bindings.put(name, new Binding(value, isConst));
    }

    PihoValue get(String name, int line) {
      for (Environment e = this; e != null; e = e.parent) {
        Binding b = e.bindings.get(name);
        if (b != null) {
          return b.value;
        }
      }
      throw new PihoException(line, "Undefined variable '" + name + "'");
    }

    void assign(String name, PihoValue value, int line) {
      for (Environment e = this; e != null; e = e.parent) {
        Binding b = e.bindings.get(name);
        if (b != null) {
          if (b.isConst) {
            throw new PihoException(line, "Cannot reassign constant '" + name + "'");
          }
          b.value = value;
          return;
        }
      }
      throw new PihoException(line, "Cannot assign to undefined variable '" + name + "'");
    }
  }

  private static final class Watcher {
    final Expr condition;
    final Stmt.Block handler;
    final Environment closureEnv;
    boolean active;

    Watcher(Expr condition, Stmt.Block handler, Environment closureEnv) {
      this.condition = condition;
      this.handler = handler;
      this.closureEnv = closureEnv;
      this.active = false;
    }
  }

  private final ArmDriver arm;
  private final SensorRegistry sensors;
  private final boolean dryRun;
  private final BooleanSupplier abortCheck;
  private final Consumer<String> outputConsumer;
  private final int maxSteps;
  private final int maxCallDepth;

  private final Environment globals = new Environment(null);
  private final Map<String, Stmt.FnDecl> functions = new HashMap<>();
  private final Map<String, Watcher> watchers = new LinkedHashMap<>();

  private int stepCount = 0;
  private int callDepth = 0;

  public PihoInterpreter(
          ArmDriver arm,
          SensorRegistry sensors,
          boolean dryRun,
          BooleanSupplier abortCheck,
          Consumer<String> outputConsumer
  ) {
    this(arm, sensors, dryRun, abortCheck, outputConsumer, DEFAULT_MAX_STEPS, DEFAULT_MAX_CALL_DEPTH);
  }

  public PihoInterpreter(
          ArmDriver arm,
          SensorRegistry sensors,
          boolean dryRun,
          BooleanSupplier abortCheck,
          Consumer<String> outputConsumer,
          int maxSteps,
          int maxCallDepth
  ) {
    this.arm = arm;
    this.sensors = sensors != null ? sensors : new SensorRegistry();
    this.dryRun = dryRun;
    this.abortCheck = abortCheck != null ? abortCheck : () -> false;
    this.outputConsumer = outputConsumer != null ? outputConsumer : s -> {};
    this.maxSteps = Math.max(100, maxSteps);
    this.maxCallDepth = Math.max(4, maxCallDepth);

    // Built-in constants
    globals.define("PI", PihoValue.number(Math.PI), true, 0);
    globals.define("HOME", PihoValue.pose(ArmPose.HOME), true, 0);
    globals.define("PARK", PihoValue.pose(ArmPose.PARK), true, 0);
  }

  public int getStepCount() {
    return stepCount;
  }

  /**
   * Executes a parsed list of statements. Returns {@code true} if execution
   * completed normally, or {@code false} if aborted cleanly via {@code abortCheck}.
   */
  public boolean execute(List<Stmt> program) {
    // Hoist top-level function declarations so helpers can be defined in any order
    for (Stmt stmt : program) {
      if (stmt instanceof Stmt.FnDecl) {
        Stmt.FnDecl fn = (Stmt.FnDecl) stmt;
        if (functions.containsKey(fn.name)) {
          throw new PihoException(fn.line, "Function '" + fn.name + "' is already defined");
        }
        functions.put(fn.name, fn);
      }
    }

    try {
      for (Stmt stmt : program) {
        if (stmt instanceof Stmt.FnDecl) {
          continue;
        }
        execStmt(stmt, globals);
      }
      return true;
    } catch (AbortedSignal ex) {
      return false;
    } catch (BreakSignal ex) {
      throw new PihoException(0, "'break' used outside of a loop");
    } catch (ContinueSignal ex) {
      throw new PihoException(0, "'continue' used outside of a loop");
    } catch (ReturnSignal ex) {
      throw new PihoException(0, "'return' used outside of a function");
    }
  }

  private void tick(int line) {
    if (abortCheck.getAsBoolean() || Thread.currentThread().isInterrupted()) {
      throw new AbortedSignal();
    }
    stepCount++;
    if (stepCount > maxSteps) {
      throw new PihoException(line, "Execution exceeded maximum step limit (" + maxSteps + "; possible infinite loop)");
    }
  }

  private void checkWatchers() {
    if (watchers.isEmpty()) {
      return;
    }
    List<Map.Entry<String, Watcher>> entries = new ArrayList<>(watchers.entrySet());
    for (Map.Entry<String, Watcher> entry : entries) {
      Watcher w = entry.getValue();
      if (w.active) {
        continue;
      }
      if (evalExpr(w.condition, w.closureEnv).isTruthy()) {
        w.active = true;
        try {
          execBlock(w.handler, new Environment(w.closureEnv));
        } finally {
          w.active = false;
        }
      }
    }
  }

  private void execStmt(Stmt stmt, Environment env) {
    tick(stmt.line);

    if (stmt instanceof Stmt.VarDecl) {
      Stmt.VarDecl decl = (Stmt.VarDecl) stmt;
      PihoValue val = evalExpr(decl.initializer, env);
      env.define(decl.name, val, decl.isConst, decl.line);
    } else if (stmt instanceof Stmt.Assign) {
      Stmt.Assign assign = (Stmt.Assign) stmt;
      PihoValue rhs = evalExpr(assign.value, env);
      if (assign.op == Token.Kind.EQ) {
        env.assign(assign.name, rhs, assign.line);
      } else {
        PihoValue current = env.get(assign.name, assign.line);
        Token.Kind binOp;
        switch (assign.op) {
          case PLUS_EQ: binOp = Token.Kind.PLUS; break;
          case MINUS_EQ: binOp = Token.Kind.MINUS; break;
          case STAR_EQ: binOp = Token.Kind.STAR; break;
          case SLASH_EQ: binOp = Token.Kind.SLASH; break;
          default: throw new PihoException(assign.line, "Unsupported assignment operator");
        }
        env.assign(assign.name, applyBinary(current, binOp, rhs, assign.line), assign.line);
      }
    } else if (stmt instanceof Stmt.ExprStmt) {
      evalExpr(((Stmt.ExprStmt) stmt).expr, env);
    } else if (stmt instanceof Stmt.Block) {
      execBlock((Stmt.Block) stmt, new Environment(env));
    } else if (stmt instanceof Stmt.If) {
      Stmt.If ifStmt = (Stmt.If) stmt;
      if (evalExpr(ifStmt.condition, env).isTruthy()) {
        execBlock(ifStmt.thenBranch, new Environment(env));
      } else if (ifStmt.elseBranch != null) {
        execStmt(ifStmt.elseBranch, env);
      }
    } else if (stmt instanceof Stmt.While) {
      Stmt.While ws = (Stmt.While) stmt;
      while (evalExpr(ws.condition, env).isTruthy()) {
        tick(ws.line);
        try {
          execBlock(ws.body, new Environment(env));
        } catch (ContinueSignal ignored) {
          // next iteration
        } catch (BreakSignal ignored) {
          break;
        }
      }
    } else if (stmt instanceof Stmt.For) {
      Stmt.For fs = (Stmt.For) stmt;
      Environment loopEnv = new Environment(env);
      if (fs.init != null) {
        execStmt(fs.init, loopEnv);
      }
      while (fs.condition == null || evalExpr(fs.condition, loopEnv).isTruthy()) {
        tick(fs.line);
        try {
          execBlock(fs.body, new Environment(loopEnv));
        } catch (ContinueSignal ignored) {
          // fall through to increment
        } catch (BreakSignal ignored) {
          break;
        }
        if (fs.increment != null) {
          execStmt(fs.increment, loopEnv);
        }
      }
    } else if (stmt instanceof Stmt.ForIn) {
      Stmt.ForIn fis = (Stmt.ForIn) stmt;
      List<PihoValue> items = evalExpr(fis.iterable, env).asList(fis.line, "for-in loop");
      for (PihoValue item : items) {
        tick(fis.line);
        Environment iterEnv = new Environment(env);
        iterEnv.define(fis.varName, item, false, fis.line);
        try {
          execBlock(fis.body, iterEnv);
        } catch (ContinueSignal ignored) {
          // next element
        } catch (BreakSignal ignored) {
          break;
        }
      }
    } else if (stmt instanceof Stmt.Repeat) {
      Stmt.Repeat rs = (Stmt.Repeat) stmt;
      int count = evalExpr(rs.count, env).asInt(rs.line, "repeat count");
      if (count < 0) {
        throw new PihoException(rs.line, "repeat count must be >= 0 (got " + count + ")");
      }
      for (int i = 0; i < count; i++) {
        tick(rs.line);
        try {
          execBlock(rs.body, new Environment(env));
        } catch (ContinueSignal ignored) {
          // next iteration
        } catch (BreakSignal ignored) {
          break;
        }
      }
    } else if (stmt instanceof Stmt.FnDecl) {
      Stmt.FnDecl fn = (Stmt.FnDecl) stmt;
      functions.put(fn.name, fn);
    } else if (stmt instanceof Stmt.Return) {
      Stmt.Return ret = (Stmt.Return) stmt;
      PihoValue val = ret.value != null ? evalExpr(ret.value, env) : PihoValue.NULL;
      throw new ReturnSignal(val);
    } else if (stmt instanceof Stmt.Break) {
      throw new BreakSignal();
    } else if (stmt instanceof Stmt.Continue) {
      throw new ContinueSignal();
    } else if (stmt instanceof Stmt.Watch) {
      Stmt.Watch w = (Stmt.Watch) stmt;
      String name = evalExpr(w.name, env).asString(w.line, "watch name");
      watchers.put(name, new Watcher(w.condition, w.handler, env));
    } else if (stmt instanceof Stmt.Unwatch) {
      Stmt.Unwatch uw = (Stmt.Unwatch) stmt;
      String name = evalExpr(uw.name, env).asString(uw.line, "unwatch name");
      watchers.remove(name);
    }
  }

  private void execBlock(Stmt.Block block, Environment blockEnv) {
    for (Stmt s : block.statements) {
      execStmt(s, blockEnv);
    }
  }

  private PihoValue evalExpr(Expr expr, Environment env) {
    if (expr instanceof Expr.Literal) {
      return ((Expr.Literal) expr).value;
    }
    if (expr instanceof Expr.Variable) {
      return env.get(((Expr.Variable) expr).name, expr.line);
    }
    if (expr instanceof Expr.ListLiteral) {
      Expr.ListLiteral ll = (Expr.ListLiteral) expr;
      List<PihoValue> items = new ArrayList<>(ll.elements.size());
      for (Expr e : ll.elements) {
        items.add(evalExpr(e, env));
      }
      return PihoValue.list(items);
    }
    if (expr instanceof Expr.Unary) {
      Expr.Unary u = (Expr.Unary) expr;
      PihoValue right = evalExpr(u.right, env);
      if (u.op == Token.Kind.MINUS) {
        if (right.getType() == PihoValue.Type.VEC3) {
          return PihoValue.vec3(right.asVec3(u.line, "negation").scale(-1.0d));
        }
        return PihoValue.number(-right.asNumber(u.line, "unary '-'"));
      }
      if (u.op == Token.Kind.BANG) {
        return PihoValue.bool(!right.isTruthy());
      }
      throw new PihoException(u.line, "Unknown unary operator: " + u.op);
    }
    if (expr instanceof Expr.Binary) {
      Expr.Binary b = (Expr.Binary) expr;
      // Short-circuit boolean operators
      if (b.op == Token.Kind.AND_AND) {
        PihoValue left = evalExpr(b.left, env);
        return left.isTruthy() ? PihoValue.bool(evalExpr(b.right, env).isTruthy()) : PihoValue.FALSE;
      }
      if (b.op == Token.Kind.OR_OR) {
        PihoValue left = evalExpr(b.left, env);
        return left.isTruthy() ? PihoValue.TRUE : PihoValue.bool(evalExpr(b.right, env).isTruthy());
      }
      PihoValue left = evalExpr(b.left, env);
      PihoValue right = evalExpr(b.right, env);
      return applyBinary(left, b.op, right, b.line);
    }
    if (expr instanceof Expr.MemberAccess) {
      Expr.MemberAccess ma = (Expr.MemberAccess) expr;
      PihoValue target = evalExpr(ma.object, env);
      return target.getField(ma.member, ma.line);
    }
    if (expr instanceof Expr.IndexAccess) {
      Expr.IndexAccess ia = (Expr.IndexAccess) expr;
      List<PihoValue> list = evalExpr(ia.target, env).asList(ia.line, "index access");
      int idx = evalExpr(ia.index, env).asInt(ia.line, "list index");
      if (idx < 0 || idx >= list.size()) {
        throw new PihoException(ia.line, "List index out of bounds: " + idx + " (size " + list.size() + ")");
      }
      return list.get(idx);
    }
    if (expr instanceof Expr.Call) {
      return evalCall((Expr.Call) expr, env);
    }
    throw new PihoException(expr.line, "Unsupported expression node");
  }

  private PihoValue applyBinary(PihoValue left, Token.Kind op, PihoValue right, int line) {
    switch (op) {
      case PLUS:
        if (left.getType() == PihoValue.Type.STRING || right.getType() == PihoValue.Type.STRING) {
          return PihoValue.string(left.displayString() + right.displayString());
        }
        if (left.getType() == PihoValue.Type.VEC3 && right.getType() == PihoValue.Type.VEC3) {
          return PihoValue.vec3(left.asVec3(line, "+").add(right.asVec3(line, "+")));
        }
        return PihoValue.number(left.asNumber(line, "+") + right.asNumber(line, "+"));
      case MINUS:
        if (left.getType() == PihoValue.Type.VEC3 && right.getType() == PihoValue.Type.VEC3) {
          return PihoValue.vec3(left.asVec3(line, "-").sub(right.asVec3(line, "-")));
        }
        return PihoValue.number(left.asNumber(line, "-") - right.asNumber(line, "-"));
      case STAR:
        if (left.getType() == PihoValue.Type.VEC3 && right.getType() == PihoValue.Type.NUMBER) {
          return PihoValue.vec3(left.asVec3(line, "*").scale(right.asNumber(line, "*")));
        }
        if (left.getType() == PihoValue.Type.NUMBER && right.getType() == PihoValue.Type.VEC3) {
          return PihoValue.vec3(right.asVec3(line, "*").scale(left.asNumber(line, "*")));
        }
        return PihoValue.number(left.asNumber(line, "*") * right.asNumber(line, "*"));
      case SLASH: {
        double denom = right.asNumber(line, "/");
        if (Math.abs(denom) < 1e-12) {
          throw new PihoException(line, "Division by zero");
        }
        return PihoValue.number(left.asNumber(line, "/") / denom);
      }
      case PERCENT: {
        double denom = right.asNumber(line, "%");
        if (Math.abs(denom) < 1e-12) {
          throw new PihoException(line, "Modulo by zero");
        }
        return PihoValue.number(left.asNumber(line, "%") % denom);
      }
      case EQ_EQ:
        return PihoValue.bool(left.equals(right));
      case BANG_EQ:
        return PihoValue.bool(!left.equals(right));
      case LT:
        return PihoValue.bool(left.asNumber(line, "<") < right.asNumber(line, "<"));
      case LT_EQ:
        return PihoValue.bool(left.asNumber(line, "<=") <= right.asNumber(line, "<="));
      case GT:
        return PihoValue.bool(left.asNumber(line, ">") > right.asNumber(line, ">"));
      case GT_EQ:
        return PihoValue.bool(left.asNumber(line, ">=") >= right.asNumber(line, ">="));
      default:
        throw new PihoException(line, "Unsupported binary operator: " + op);
    }
  }

  private PihoValue evalCall(Expr.Call call, Environment env) {
    // Namespace call: arm.<method>(...) or sensor.<method>(...)
    if (call.callee instanceof Expr.MemberAccess) {
      Expr.MemberAccess ma = (Expr.MemberAccess) call.callee;
      if (ma.object instanceof Expr.Variable) {
        String ns = ((Expr.Variable) ma.object).name;
        if ("arm".equals(ns)) {
          return callArmMethod(ma.member, evalArgs(call.args, env), call.line);
        }
        if ("sensor".equals(ns)) {
          return callSensorMethod(ma.member, evalArgs(call.args, env), call.line);
        }
      }
      throw new PihoException(call.line, "Unknown method call '." + ma.member + "(...)'");
    }

    if (!(call.callee instanceof Expr.Variable)) {
      throw new PihoException(call.line, "Expression is not callable");
    }
    String fnName = ((Expr.Variable) call.callee).name;

    // Special lazy-evaluated form: wait_until(conditionExpr, timeoutMs)
    if ("wait_until".equals(fnName)) {
      return execWaitUntil(call.args, env, call.line);
    }

    List<PihoValue> args = evalArgs(call.args, env);

    // User-defined function
    Stmt.FnDecl userFn = functions.get(fnName);
    if (userFn != null) {
      if (args.size() != userFn.params.size()) {
        throw new PihoException(call.line, "Function '" + fnName + "' expects "
                + userFn.params.size() + " argument(s), got " + args.size());
      }
      callDepth++;
      if (callDepth > maxCallDepth) {
        throw new PihoException(call.line, "Maximum call stack depth (" + maxCallDepth + ") exceeded in '" + fnName + "'");
      }
      Environment fnEnv = new Environment(globals);
      for (int i = 0; i < userFn.params.size(); i++) {
        fnEnv.define(userFn.params.get(i), args.get(i), false, userFn.line);
      }
      try {
        execBlock(userFn.body, fnEnv);
        return PihoValue.NULL;
      } catch (ReturnSignal ret) {
        return ret.value;
      } finally {
        callDepth--;
      }
    }

    // Built-in global functions
    return callBuiltin(fnName, args, call.line);
  }

  private List<PihoValue> evalArgs(List<Expr> exprs, Environment env) {
    List<PihoValue> values = new ArrayList<>(exprs.size());
    for (Expr e : exprs) {
      values.add(evalExpr(e, env));
    }
    return values;
  }

  private PihoValue execWaitUntil(List<Expr> args, Environment env, int line) {
    if (args.size() != 2) {
      throw new PihoException(line, "wait_until(condition, timeoutMs) requires exactly 2 arguments");
    }
    Expr condExpr = args.get(0);
    int timeoutMs = evalExpr(args.get(1), env).asInt(line, "wait_until timeoutMs");
    if (timeoutMs < 0 || timeoutMs > 300_000) {
      throw new PihoException(line, "wait_until timeout out of range (0..300000 ms)");
    }

    if (evalExpr(condExpr, env).isTruthy()) {
      return PihoValue.TRUE;
    }
    if (dryRun) {
      // Never block during static verification; return false (timeout path) if not already true
      return PihoValue.FALSE;
    }

    long deadline = System.currentTimeMillis() + timeoutMs;
    while (System.currentTimeMillis() < deadline) {
      tick(line);
      checkWatchers();
      if (evalExpr(condExpr, env).isTruthy()) {
        return PihoValue.TRUE;
      }
      long remaining = deadline - System.currentTimeMillis();
      if (remaining <= 0) {
        break;
      }
      try {
        Thread.sleep(Math.min(POLL_SLICE_MS, remaining));
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new AbortedSignal();
      }
    }
    return PihoValue.bool(evalExpr(condExpr, env).isTruthy());
  }

  private PihoValue callArmMethod(String method, List<PihoValue> args, int line) {
    checkWatchers();

    switch (method) {
      case "home":
        expectArity("arm.home", args, 0, line);
        if (!arm.moveToPose(ArmPose.HOME)) {
          throw new PihoException(line, "arm.home() blocked by collision detector");
        }
        return PihoValue.TRUE;

      case "park":
        expectArity("arm.park", args, 0, line);
        if (!arm.moveToPose(ArmPose.PARK)) {
          throw new PihoException(line, "arm.park() blocked by collision detector");
        }
        return PihoValue.TRUE;

      case "relax":
        expectArity("arm.relax", args, 0, line);
        arm.relax();
        return PihoValue.NULL;

      case "stop":
        expectArity("arm.stop", args, 0, line);
        arm.stop();
        return PihoValue.NULL;

      case "speed": {
        expectArity("arm.speed", args, 1, line);
        int sp = args.get(0).asInt(line, "arm.speed");
        if (sp < 1 || sp > 100) {
          throw new PihoException(line, "arm.speed expects 1..100 (got " + sp + ")");
        }
        arm.setSpeed(sp);
        return PihoValue.NULL;
      }

      case "sh": {
        expectArity("arm.sh", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.sh"), -90, 90, "arm.sh", line);
        arm.moveShoulderHorizontal(deg);
        return PihoValue.TRUE;
      }

      case "sv": {
        expectArity("arm.sv", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.sv"), -90, 90, "arm.sv", line);
        if (!arm.moveShoulderVertical(deg)) {
          throw new PihoException(line, "arm.sv(" + deg + ") would cause a collision");
        }
        return PihoValue.TRUE;
      }

      case "ev": {
        expectArity("arm.ev", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.ev"), -90, 90, "arm.ev", line);
        if (!arm.moveElbowVertical(deg)) {
          throw new PihoException(line, "arm.ev(" + deg + ") would cause a collision");
        }
        return PihoValue.TRUE;
      }

      case "wr": {
        expectArity("arm.wr", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.wr"), -90, 90, "arm.wr", line);
        arm.rotateWrist(deg);
        return PihoValue.TRUE;
      }

      case "wv": {
        expectArity("arm.wv", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.wv"), -90, 90, "arm.wv", line);
        if (!arm.moveWristVertical(deg)) {
          throw new PihoException(line, "arm.wv(" + deg + ") would cause a collision");
        }
        return PihoValue.TRUE;
      }

      case "open":
        expectArity("arm.open", args, 0, line);
        arm.openClamp();
        return PihoValue.TRUE;

      case "close":
        expectArity("arm.close", args, 0, line);
        arm.closeClamp();
        return PihoValue.TRUE;

      case "clamp": {
        expectArity("arm.clamp", args, 1, line);
        int deg = requireRange(args.get(0).asInt(line, "arm.clamp"), Clamp.MIN, Clamp.MAX, "arm.clamp", line);
        arm.setClamp(deg);
        return PihoValue.TRUE;
      }

      case "move": {
        ArmPose target;
        if (args.size() == 1) {
          target = args.get(0).asPose(line, "arm.move(pose)");
        } else if (args.size() == 6) {
          int sh = requireRange(args.get(0).asInt(line, "sh"), -90, 90, "sh", line);
          int sv = requireRange(args.get(1).asInt(line, "sv"), -90, 90, "sv", line);
          int ev = requireRange(args.get(2).asInt(line, "ev"), -90, 90, "ev", line);
          int wr = requireRange(args.get(3).asInt(line, "wr"), -90, 90, "wr", line);
          int wv = requireRange(args.get(4).asInt(line, "wv"), -90, 90, "wv", line);
          int cs = requireRange(args.get(5).asInt(line, "cs"), Clamp.MIN, Clamp.MAX, "cs", line);
          target = new ArmPose(sh, sv, ev, wr, wv, cs);
        } else {
          throw new PihoException(line, "arm.move expects either (pose) or (sh, sv, ev, wr, wv, cs)");
        }
        if (!arm.moveToPose(target)) {
          throw new PihoException(line, "arm.move(" + target + ") would cause a collision");
        }
        return PihoValue.TRUE;
      }

      case "goto": {
        double x, y, z, pitch;
        if (args.size() == 2) {
          PihoValue.Vec3 v = args.get(0).asVec3(line, "arm.goto(vec3, pitch)");
          x = v.x;
          y = v.y;
          z = v.z;
          pitch = args.get(1).asNumber(line, "pitch");
        } else if (args.size() == 4) {
          x = args.get(0).asNumber(line, "x");
          y = args.get(1).asNumber(line, "y");
          z = args.get(2).asNumber(line, "z");
          pitch = args.get(3).asNumber(line, "pitch");
        } else {
          throw new PihoException(line, "arm.goto expects (vec3, pitch) or (x, y, z, pitch)");
        }
        if (!arm.moveToCartesian(x, y, z, pitch)) {
          throw new PihoException(line, String.format(
                  "arm.goto(%.3f, %.3f, %.3f, %.1f) is unreachable or would collide", x, y, z, pitch));
        }
        return PihoValue.TRUE;
      }

      case "pose":
        expectArity("arm.pose", args, 0, line);
        return PihoValue.pose(arm.getCurrentPose());

      case "position": {
        expectArity("arm.position", args, 0, line);
        double[] xyz = InverseKinematics.forwardKinematics(arm.getCurrentPose(), arm.getGeometry());
        return PihoValue.vec3(xyz[0], xyz[1], xyz[2]);
      }

      default:
        throw new PihoException(line, "Unknown arm method 'arm." + method + "'");
    }
  }

  private PihoValue callSensorMethod(String method, List<PihoValue> args, int line) {
    switch (method) {
      case "read": {
        if (args.size() == 1) {
          String name = args.get(0).asString(line, "sensor.read name");
          return PihoValue.number(sensors.readOrDefault(name, 0.0d));
        } else if (args.size() == 2) {
          String name = args.get(0).asString(line, "sensor.read name");
          double def = args.get(1).asNumber(line, "sensor.read default");
          return PihoValue.number(sensors.readOrDefault(name, def));
        }
        throw new PihoException(line, "sensor.read expects (name) or (name, defaultValue)");
      }
      case "exists": {
        expectArity("sensor.exists", args, 1, line);
        return PihoValue.bool(sensors.exists(args.get(0).asString(line, "sensor.exists name")));
      }
      case "set": {
        expectArity("sensor.set", args, 2, line);
        String name = args.get(0).asString(line, "sensor.set name");
        double val = args.get(1).asNumber(line, "sensor.set value");
        sensors.set(name, val);
        return PihoValue.NULL;
      }
      default:
        throw new PihoException(line, "Unknown sensor method 'sensor." + method + "'");
    }
  }

  private PihoValue callBuiltin(String name, List<PihoValue> args, int line) {
    switch (name) {
      case "vec3":
        expectArity("vec3", args, 3, line);
        return PihoValue.vec3(
                args.get(0).asNumber(line, "vec3.x"),
                args.get(1).asNumber(line, "vec3.y"),
                args.get(2).asNumber(line, "vec3.z")
        );

      case "pose": {
        expectArity("pose", args, 6, line);
        int sh = requireRange(args.get(0).asInt(line, "sh"), -90, 90, "sh", line);
        int sv = requireRange(args.get(1).asInt(line, "sv"), -90, 90, "sv", line);
        int ev = requireRange(args.get(2).asInt(line, "ev"), -90, 90, "ev", line);
        int wr = requireRange(args.get(3).asInt(line, "wr"), -90, 90, "wr", line);
        int wv = requireRange(args.get(4).asInt(line, "wv"), -90, 90, "wv", line);
        int cs = requireRange(args.get(5).asInt(line, "cs"), Clamp.MIN, Clamp.MAX, "cs", line);
        return PihoValue.pose(new ArmPose(sh, sv, ev, wr, wv, cs));
      }

      case "wait": {
        expectArity("wait", args, 1, line);
        int ms = args.get(0).asInt(line, "wait");
        if (ms < 0 || ms > 300_000) {
          throw new PihoException(line, "wait duration out of range (0..300000 ms)");
        }
        if (!dryRun && ms > 0) {
          long end = System.currentTimeMillis() + ms;
          while (System.currentTimeMillis() < end) {
            tick(line);
            checkWatchers();
            long rem = end - System.currentTimeMillis();
            if (rem <= 0) {
              break;
            }
            try {
              Thread.sleep(Math.min(POLL_SLICE_MS, rem));
            } catch (InterruptedException ex) {
              Thread.currentThread().interrupt();
              throw new AbortedSignal();
            }
          }
        }
        return PihoValue.NULL;
      }

      case "print": {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < args.size(); i++) {
          if (i > 0) {
            sb.append(' ');
          }
          sb.append(args.get(i).displayString());
        }
        if (!dryRun) {
          outputConsumer.accept(sb.toString());
        }
        return PihoValue.NULL;
      }

      case "abs":
        expectArity("abs", args, 1, line);
        return PihoValue.number(Math.abs(args.get(0).asNumber(line, "abs")));
      case "min":
        expectArity("min", args, 2, line);
        return PihoValue.number(Math.min(args.get(0).asNumber(line, "min"), args.get(1).asNumber(line, "min")));
      case "max":
        expectArity("max", args, 2, line);
        return PihoValue.number(Math.max(args.get(0).asNumber(line, "max"), args.get(1).asNumber(line, "max")));
      case "clamp": {
        expectArity("clamp", args, 3, line);
        double v = args.get(0).asNumber(line, "clamp");
        double lo = args.get(1).asNumber(line, "clamp");
        double hi = args.get(2).asNumber(line, "clamp");
        return PihoValue.number(Math.max(lo, Math.min(hi, v)));
      }
      case "sin":
        expectArity("sin", args, 1, line);
        return PihoValue.number(Math.sin(Math.toRadians(args.get(0).asNumber(line, "sin"))));
      case "cos":
        expectArity("cos", args, 1, line);
        return PihoValue.number(Math.cos(Math.toRadians(args.get(0).asNumber(line, "cos"))));
      case "tan":
        expectArity("tan", args, 1, line);
        return PihoValue.number(Math.tan(Math.toRadians(args.get(0).asNumber(line, "tan"))));
      case "sqrt": {
        expectArity("sqrt", args, 1, line);
        double v = args.get(0).asNumber(line, "sqrt");
        if (v < 0) {
          throw new PihoException(line, "sqrt of negative number");
        }
        return PihoValue.number(Math.sqrt(v));
      }
      case "hypot":
        expectArity("hypot", args, 2, line);
        return PihoValue.number(Math.hypot(args.get(0).asNumber(line, "hypot"), args.get(1).asNumber(line, "hypot")));
      case "round":
        expectArity("round", args, 1, line);
        return PihoValue.number(Math.round(args.get(0).asNumber(line, "round")));
      case "floor":
        expectArity("floor", args, 1, line);
        return PihoValue.number(Math.floor(args.get(0).asNumber(line, "floor")));
      case "ceil":
        expectArity("ceil", args, 1, line);
        return PihoValue.number(Math.ceil(args.get(0).asNumber(line, "ceil")));
      case "len": {
        expectArity("len", args, 1, line);
        PihoValue v = args.get(0);
        if (v.getType() == PihoValue.Type.LIST) {
          return PihoValue.number(v.asList(line, "len").size());
        }
        if (v.getType() == PihoValue.Type.STRING) {
          return PihoValue.number(v.asString(line, "len").length());
        }
        throw new PihoException(line, "len() expects list or string");
      }
      case "range": {
        if (args.size() < 2 || args.size() > 3) {
          throw new PihoException(line, "range expects (start, end) or (start, end, step)");
        }
        double start = args.get(0).asNumber(line, "range start");
        double end = args.get(1).asNumber(line, "range end");
        double step = args.size() == 3 ? args.get(2).asNumber(line, "range step") : (start <= end ? 1.0d : -1.0d);
        if (Math.abs(step) < 1e-9) {
          throw new PihoException(line, "range step must not be 0");
        }
        List<PihoValue> out = new ArrayList<>();
        if (step > 0) {
          for (double cur = start; cur < end - 1e-9; cur += step) {
            if (out.size() >= 10_000) {
              throw new PihoException(line, "range exceeds maximum size (10000)");
            }
            out.add(PihoValue.number(cur));
          }
        } else {
          for (double cur = start; cur > end + 1e-9; cur += step) {
            if (out.size() >= 10_000) {
              throw new PihoException(line, "range exceeds maximum size (10000)");
            }
            out.add(PihoValue.number(cur));
          }
        }
        return PihoValue.list(out);
      }
      default:
        throw new PihoException(line, "Unknown function '" + name + "'");
    }
  }

  private static void expectArity(String name, List<PihoValue> args, int expected, int line) {
    if (args.size() != expected) {
      throw new PihoException(line, name + " expects " + expected + " argument(s), got " + args.size());
    }
  }

  private static int requireRange(int val, int min, int max, String label, int line) {
    if (val < min || val > max) {
      throw new PihoException(line, label + " angle out of range [" + min + ", " + max + "] (got " + val + ")");
    }
    return val;
  }
}
