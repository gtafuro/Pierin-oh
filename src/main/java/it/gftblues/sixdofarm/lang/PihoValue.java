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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * First-class runtime value in Pierin-oh! Script 2.0.
 *
 * <p>Supports {@code Number}, {@code Boolean}, {@code String}, {@code Vec3},
 * {@code Pose}, {@code List}, and {@code Null}.</p>
 *
 * @since 2.0
 */
public final class PihoValue {

  public enum Type {
    NULL, NUMBER, BOOLEAN, STRING, VEC3, POSE, LIST
  }

  public static final class Vec3 {
    public final double x;
    public final double y;
    public final double z;

    public Vec3(double x, double y, double z) {
      this.x = x;
      this.y = y;
      this.z = z;
    }

    public Vec3 add(Vec3 o) {
      return new Vec3(x + o.x, y + o.y, z + o.z);
    }

    public Vec3 sub(Vec3 o) {
      return new Vec3(x - o.x, y - o.y, z - o.z);
    }

    public Vec3 scale(double s) {
      return new Vec3(x * s, y * s, z * s);
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) {
        return true;
      }
      if (!(obj instanceof Vec3)) {
        return false;
      }
      Vec3 o = (Vec3) obj;
      return Double.compare(x, o.x) == 0
              && Double.compare(y, o.y) == 0
              && Double.compare(z, o.z) == 0;
    }

    @Override
    public int hashCode() {
      return Objects.hash(x, y, z);
    }

    @Override
    public String toString() {
      return String.format(Locale.US, "vec3(%.3f, %.3f, %.3f)", x, y, z);
    }
  }

  public static final PihoValue NULL = new PihoValue(Type.NULL, null);
  public static final PihoValue TRUE = new PihoValue(Type.BOOLEAN, Boolean.TRUE);
  public static final PihoValue FALSE = new PihoValue(Type.BOOLEAN, Boolean.FALSE);

  private final Type type;
  private final Object value;

  private PihoValue(Type type, Object value) {
    this.type = type;
    this.value = value;
  }

  public static PihoValue number(double d) {
    return new PihoValue(Type.NUMBER, d);
  }

  public static PihoValue bool(boolean b) {
    return b ? TRUE : FALSE;
  }

  public static PihoValue string(String s) {
    return new PihoValue(Type.STRING, s != null ? s : "");
  }

  public static PihoValue vec3(double x, double y, double z) {
    return new PihoValue(Type.VEC3, new Vec3(x, y, z));
  }

  public static PihoValue vec3(Vec3 v) {
    return new PihoValue(Type.VEC3, v);
  }

  public static PihoValue pose(ArmPose pose) {
    return new PihoValue(Type.POSE, pose);
  }

  public static PihoValue list(List<PihoValue> items) {
    return new PihoValue(Type.LIST, Collections.unmodifiableList(new ArrayList<>(items)));
  }

  public Type getType() {
    return type;
  }

  public double asNumber(int line, String context) {
    if (type != Type.NUMBER) {
      throw new PihoException(line, "Expected number for " + context + ", got " + type);
    }
    return (Double) value;
  }

  public int asInt(int line, String context) {
    return (int) Math.round(asNumber(line, context));
  }

  public boolean isTruthy() {
    switch (type) {
      case NULL:
        return false;
      case BOOLEAN:
        return (Boolean) value;
      case NUMBER:
        return ((Double) value) != 0.0d;
      case STRING:
        return !((String) value).isEmpty();
      case LIST:
        return !((List<?>) value).isEmpty();
      default:
        return true;
    }
  }

  public String asString(int line, String context) {
    if (type != Type.STRING) {
      throw new PihoException(line, "Expected string for " + context + ", got " + type);
    }
    return (String) value;
  }

  public Vec3 asVec3(int line, String context) {
    if (type != Type.VEC3) {
      throw new PihoException(line, "Expected vec3 for " + context + ", got " + type);
    }
    return (Vec3) value;
  }

  public ArmPose asPose(int line, String context) {
    if (type != Type.POSE) {
      throw new PihoException(line, "Expected pose for " + context + ", got " + type);
    }
    return (ArmPose) value;
  }

  @SuppressWarnings("unchecked")
  public List<PihoValue> asList(int line, String context) {
    if (type != Type.LIST) {
      throw new PihoException(line, "Expected list for " + context + ", got " + type);
    }
    return (List<PihoValue>) value;
  }

  public PihoValue getField(String field, int line) {
    if (type == Type.VEC3) {
      Vec3 v = (Vec3) value;
      switch (field) {
        case "x": return number(v.x);
        case "y": return number(v.y);
        case "z": return number(v.z);
        default: break;
      }
    } else if (type == Type.POSE) {
      ArmPose p = (ArmPose) value;
      switch (field) {
        case "sh": return number(p.getShoulderHorizontal());
        case "sv": return number(p.getShoulderVertical());
        case "ev": return number(p.getElbowVertical());
        case "wr": return number(p.getWristRotation());
        case "wv": return number(p.getWristVertical());
        case "cs": return number(p.getClamp());
        default: break;
      }
    } else if (type == Type.LIST) {
      List<?> list = (List<?>) value;
      if ("length".equals(field) || "size".equals(field)) {
        return number(list.size());
      }
    } else if (type == Type.STRING) {
      if ("length".equals(field)) {
        return number(((String) value).length());
      }
    }
    throw new PihoException(line, "Unknown property '" + field + "' on " + type);
  }

  public String displayString() {
    switch (type) {
      case NULL:
        return "null";
      case NUMBER: {
        double d = (Double) value;
        if (d == Math.rint(d) && Math.abs(d) < 1e15) {
          return Long.toString((long) d);
        }
        return String.format(Locale.US, "%s", d);
      }
      case BOOLEAN:
        return Boolean.toString((Boolean) value);
      case STRING:
        return (String) value;
      case VEC3:
        return value.toString();
      case POSE: {
        ArmPose p = (ArmPose) value;
        return String.format(Locale.US, "pose(%d, %d, %d, %d, %d, %d)",
                p.getShoulderHorizontal(), p.getShoulderVertical(), p.getElbowVertical(),
                p.getWristRotation(), p.getWristVertical(), p.getClamp());
      }
      case LIST: {
        @SuppressWarnings("unchecked")
        List<PihoValue> items = (List<PihoValue>) value;
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
          if (i > 0) {
            sb.append(", ");
          }
          sb.append(items.get(i).displayString());
        }
        sb.append("]");
        return sb.toString();
      }
      default:
        return "";
    }
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof PihoValue)) {
      return false;
    }
    PihoValue other = (PihoValue) obj;
    if (this.type != other.type) {
      return false;
    }
    if (this.type == Type.NUMBER) {
      return Math.abs((Double) this.value - (Double) other.value) < 1e-9;
    }
    return Objects.equals(this.value, other.value);
  }

  @Override
  public int hashCode() {
    return Objects.hash(type, value);
  }

  @Override
  public String toString() {
    return displayString();
  }
}
