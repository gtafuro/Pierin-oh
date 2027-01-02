package it.gftblues.sixdofarm.controllers;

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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Lightweight loopback-only HTTP bridge allowing a host browser (such as Chrome
 * on ChromeOS/Chromebook, where USB HID gamepads are not exposed to the Linux
 * container) to stream HTML5 Gamepad API inputs to Pierin-oh!.
 *
 * <p>Binds strictly to {@code 127.0.0.1} (default port {@code 8766}) and supports
 * both incremental D-pad/SideWinder control and absolute analog stick control.</p>
 *
 * @since 2.0
 */
public class BrowserGamepadBridge {

  public static final int DEFAULT_PORT = 8766;
  public static final int MAX_BODY_BYTES = 16 * 1024;

  /**
   * Snapshot of a gamepad state posted from the browser.
   */
  public static final class GamepadState {
    public final String name;
    public final boolean incremental;
    public final float[] axes;
    public final boolean[] buttons;

    public GamepadState(String name, boolean incremental, float[] axes, boolean[] buttons) {
      this.name = name != null && !name.isBlank() ? name : "Browser Gamepad";
      this.incremental = incremental;
      this.axes = axes != null ? Arrays.copyOf(axes, axes.length) : new float[0];
      this.buttons = buttons != null ? Arrays.copyOf(buttons, buttons.length) : new boolean[0];
    }
  }

  private static final String BRIDGE_HTML =
          "<!DOCTYPE html>\n"
          + "<html lang=\"en\">\n"
          + "<head>\n"
          + "<meta charset=\"utf-8\">\n"
          + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n"
          + "<title>Pierin-oh! Gamepad Bridge</title>\n"
          + "<style>\n"
          + "  body{font-family:system-ui,-apple-system,sans-serif;background:#14171c;color:#e6edf3;"
          + "margin:0;padding:20px;display:flex;flex-direction:column;align-items:center;gap:14px}\n"
          + "  h1{margin:0;font-size:1.3rem}\n"
          + "  .card{background:#1d222a;border:1px solid #30363d;border-radius:10px;padding:16px;"
          + "max-width:640px;width:100%;box-sizing:border-box}\n"
          + "  .row{display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin-bottom:12px}\n"
          + "  select,button{padding:7px 12px;border-radius:6px;border:1px solid #444c56;background:#262c36;"
          + "color:#e6edf3;font-size:0.9rem;cursor:pointer}\n"
          + "  .badge{display:inline-block;padding:4px 10px;border-radius:12px;font-size:0.85rem;font-weight:600}\n"
          + "  .ok{background:#1f3d2b;color:#3fb950}\n"
          + "  .wait{background:#342a16;color:#d29922}\n"
          + "  .err{background:#3d1f20;color:#f85149}\n"
          + "  .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(95px,1fr));gap:8px;margin-top:10px}\n"
          + "  .cell{background:#262c36;border:1px solid #30363d;border-radius:6px;padding:6px 8px;font-size:0.82rem;text-align:center}\n"
          + "  .cell.active{background:#238636;border-color:#2ea043;color:#fff;font-weight:600}\n"
          + "  table{width:100%;border-collapse:collapse;font-size:0.86rem;margin-top:10px}\n"
          + "  th,td{border-bottom:1px solid #30363d;padding:5px 6px;text-align:left}\n"
          + "  th{color:#8b949e}\n"
          + "</style>\n"
          + "</head>\n"
          + "<body>\n"
          + "<h1>Pierin-oh! Browser Gamepad Bridge</h1>\n"
          + "<div class=\"card\">\n"
          + "  <div class=\"row\">\n"
          + "    <span id=\"padStatus\" class=\"badge wait\">Press any button on your controller...</span>\n"
          + "    <span id=\"linkStatus\" class=\"badge wait\">Waiting</span>\n"
          + "  </div>\n"
          + "  <div class=\"row\">\n"
          + "    <label for=\"modeSelect\">Mode:</label>\n"
          + "    <select id=\"modeSelect\">\n"
          + "      <option value=\"incremental\" selected>Incremental (D-Pad / SideWinder)</option>\n"
          + "      <option value=\"absolute\">Absolute (Analog Stick)</option>\n"
          + "    </select>\n"
          + "  </div>\n"
          + "  <div id=\"axesGrid\" class=\"grid\"></div>\n"
          + "  <div id=\"btnsGrid\" class=\"grid\"></div>\n"
          + "</div>\n"
          + "<div class=\"card\">\n"
          + "  <strong>Controls Mapping</strong>\n"
          + "  <table>\n"
          + "    <tr><th>Input</th><th>Incremental (SideWinder / D-Pad)</th><th>Absolute (Analog)</th></tr>\n"
          + "    <tr><td>Axis 0 (Left / Right)</td><td>Shoulder Horizontal (SH) step</td><td>SH angle (-90..+90)</td></tr>\n"
          + "    <tr><td>Axis 1 (Up / Down)</td><td>Shoulder Vertical (SV) step</td><td>SV angle (-90..+90)</td></tr>\n"
          + "    <tr><td>Button 0 / 1 (A / B)</td><td>Open / Close Clamp</td><td>Open / Close Clamp</td></tr>\n"
          + "    <tr><td>Button 2 / 3 (X / Y)</td><td>Elbow Vertical (EV) up / down</td><td>Elbow Vertical (EV)</td></tr>\n"
          + "    <tr><td>Button 4 / 5 (L / R)</td><td>Wrist Rotate (WR) left / right</td><td>Wrist Rotate (WR)</td></tr>\n"
          + "    <tr><td>Button 6 / 7</td><td>Wrist Vertical (WV) up / down</td><td>Wrist Vertical (WV)</td></tr>\n"
          + "    <tr><td>Axis 2 / 3 (if present)</td><td>Wrist Rotate / Elbow step</td><td>Z Rotation / Clamp Slider</td></tr>\n"
          + "  </table>\n"
          + "</div>\n"
          + "<script>\n"
          + "const padStatus = document.getElementById('padStatus');\n"
          + "const linkStatus = document.getElementById('linkStatus');\n"
          + "const modeSelect = document.getElementById('modeSelect');\n"
          + "const axesGrid = document.getElementById('axesGrid');\n"
          + "const btnsGrid = document.getElementById('btnsGrid');\n"
          + "let lastPayload = '';\n"
          + "let lastSendTs = 0;\n"
          + "let sending = false;\n"
          + "\n"
          + "function findPad() {\n"
          + "  const pads = navigator.getGamepads ? navigator.getGamepads() : [];\n"
          + "  for (let i = 0; i < pads.length; i++) {\n"
          + "    if (pads[i] && pads[i].connected) return pads[i];\n"
          + "  }\n"
          + "  return null;\n"
          + "}\n"
          + "\n"
          + "function renderPad(pad) {\n"
          + "  if (!pad) {\n"
          + "    padStatus.textContent = 'Press any button on your controller...';\n"
          + "    padStatus.className = 'badge wait';\n"
          + "    axesGrid.innerHTML = '';\n"
          + "    btnsGrid.innerHTML = '';\n"
          + "    return;\n"
          + "  }\n"
          + "  padStatus.textContent = pad.id;\n"
          + "  padStatus.className = 'badge ok';\n"
          + "  axesGrid.innerHTML = pad.axes.map((v, i) => {\n"
          + "    const act = Math.abs(v) > 0.2;\n"
          + "    return '<div class=\"cell' + (act ? ' active' : '') + '\">Axis ' + i + ': ' + v.toFixed(2) + '</div>';\n"
          + "  }).join('');\n"
          + "  btnsGrid.innerHTML = pad.buttons.map((b, i) => {\n"
          + "    const p = typeof b === 'object' ? b.pressed : (b > 0.5);\n"
          + "    return '<div class=\"cell' + (p ? ' active' : '') + '\">Btn ' + i + '</div>';\n"
          + "  }).join('');\n"
          + "}\n"
          + "\n"
          + "async function postState(body) {\n"
          + "  if (sending) return;\n"
          + "  sending = true;\n"
          + "  try {\n"
          + "    const r = await fetch('/state', { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body });\n"
          + "    if (r.ok) {\n"
          + "      linkStatus.textContent = 'Connected to Pierin-oh!';\n"
          + "      linkStatus.className = 'badge ok';\n"
          + "    } else {\n"
          + "      linkStatus.textContent = 'HTTP ' + r.status;\n"
          + "      linkStatus.className = 'badge err';\n"
          + "    }\n"
          + "  } catch (e) {\n"
          + "    linkStatus.textContent = 'Bridge disconnected';\n"
          + "    linkStatus.className = 'badge err';\n"
          + "  } finally {\n"
          + "    sending = false;\n"
          + "  }\n"
          + "}\n"
          + "\n"
          + "setInterval(() => {\n"
          + "  const pad = findPad();\n"
          + "  renderPad(pad);\n"
          + "  if (!pad) return;\n"
          + "  const mode = modeSelect.value;\n"
          + "  const axes = Array.from(pad.axes).map(v => Math.abs(v) < 0.12 ? 0 : Number(v.toFixed(3)));\n"
          + "  const btns = Array.from(pad.buttons).map(b => (typeof b === 'object' ? b.pressed : b > 0.5) ? 1 : 0);\n"
          + "  const anyActive = axes.some(v => v !== 0) || btns.some(v => v === 1);\n"
          + "  const body = 'name=' + pad.id.replace(/[\\r\\n]+/g, ' ') + '\\n'\n"
          + "             + 'mode=' + mode + '\\n'\n"
          + "             + 'axes=' + axes.join(',') + '\\n'\n"
          + "             + 'buttons=' + btns.join(',') + '\\n';\n"
          + "  const now = Date.now();\n"
          + "  if (body !== lastPayload || (mode === 'incremental' && anyActive) || (now - lastSendTs >= 1000)) {\n"
          + "    lastPayload = body;\n"
          + "    lastSendTs = now;\n"
          + "    postState(body);\n"
          + "  }\n"
          + "}, 60);\n"
          + "</script>\n"
          + "</body>\n"
          + "</html>\n";

  private final int requestedPort;
  private HttpServer server;
  private ExecutorService executor;
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final AtomicLong eventsReceived = new AtomicLong(0L);
  private final AtomicReference<String> lastControllerName = new AtomicReference<>(null);
  private volatile Consumer<GamepadState> stateConsumer;

  public BrowserGamepadBridge() {
    this(DEFAULT_PORT);
  }

  public BrowserGamepadBridge(int port) {
    this.requestedPort = port;
  }

  public void setStateConsumer(Consumer<GamepadState> stateConsumer) {
    this.stateConsumer = stateConsumer;
  }

  public synchronized void start() throws IOException {
    if (running.get()) {
      return;
    }
    InetSocketAddress bindAddr = new InetSocketAddress(InetAddress.getLoopbackAddress(), requestedPort);
    server = HttpServer.create(bindAddr, 0);
    server.createContext("/", this::handleRoot);
    server.createContext("/state", this::handleState);
    server.createContext("/status", this::handleStatus);
    executor = Executors.newFixedThreadPool(2, r -> {
      Thread t = new Thread(r, "Pierin-oh-GamepadBridge");
      t.setDaemon(true);
      return t;
    });
    server.setExecutor(executor);
    running.set(true);
    server.start();
  }

  public synchronized void stop() {
    running.set(false);
    if (server != null) {
      server.stop(0);
      server = null;
    }
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
    lastControllerName.set(null);
  }

  public boolean isRunning() {
    return running.get();
  }

  public int getPort() {
    HttpServer s = this.server;
    return s != null ? s.getAddress().getPort() : requestedPort;
  }

  public String getUrl() {
    return "http://localhost:" + getPort();
  }

  public long getEventsReceived() {
    return eventsReceived.get();
  }

  public String getLastControllerName() {
    return lastControllerName.get();
  }

  private void handleRoot(HttpExchange exchange) throws IOException {
    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendEmpty(exchange, 405);
      return;
    }
    byte[] body = BRIDGE_HTML.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(200, body.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(body);
    }
  }

  private void handleStatus(HttpExchange exchange) throws IOException {
    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendEmpty(exchange, 405);
      return;
    }
    String ctrl = lastControllerName.get();
    String escaped = ctrl == null ? "" : ctrl.replace("\\", "\\\\").replace("\"", "\\\"");
    String json = String.format(
            "{\"running\":%b,\"controller\":\"%s\",\"eventsReceived\":%d}",
            running.get(), escaped, eventsReceived.get());
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(200, body.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(body);
    }
  }

  private void handleState(HttpExchange exchange) throws IOException {
    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendEmpty(exchange, 405);
      return;
    }
    String text;
    try (InputStream is = exchange.getRequestBody()) {
      ByteArrayOutputStream baos = new ByteArrayOutputStream(512);
      byte[] buf = new byte[1024];
      int total = 0;
      int n;
      while ((n = is.read(buf)) != -1) {
        total += n;
        if (total > MAX_BODY_BYTES) {
          sendEmpty(exchange, 413);
          return;
        }
        baos.write(buf, 0, n);
      }
      text = baos.toString(StandardCharsets.UTF_8);
    }
    GamepadState state = parseState(text);
    if (state == null) {
      sendEmpty(exchange, 400);
      return;
    }
    lastControllerName.set(state.name);
    eventsReceived.incrementAndGet();
    Consumer<GamepadState> consumer = this.stateConsumer;
    if (consumer != null) {
      consumer.accept(state);
    }
    sendEmpty(exchange, 204);
  }

  static GamepadState parseState(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    Map<String, String> kv = new HashMap<>();
    for (String rawLine : text.split("\\r?\\n")) {
      int eq = rawLine.indexOf('=');
      if (eq > 0) {
        kv.put(rawLine.substring(0, eq).trim(), rawLine.substring(eq + 1).trim());
      }
    }
    if (kv.isEmpty()) {
      return null;
    }
    String name = kv.getOrDefault("name", "Browser Gamepad");
    boolean incremental = !"absolute".equalsIgnoreCase(kv.getOrDefault("mode", "incremental"));
    float[] axes = parseFloatList(kv.get("axes"));
    boolean[] buttons = parseBoolList(kv.get("buttons"));
    return new GamepadState(name, incremental, axes, buttons);
  }

  private static float[] parseFloatList(String raw) {
    if (raw == null || raw.isBlank()) {
      return new float[0];
    }
    String[] parts = raw.split(",");
    float[] out = new float[parts.length];
    for (int i = 0; i < parts.length; i++) {
      try {
        out[i] = Float.parseFloat(parts[i].trim());
      } catch (NumberFormatException ex) {
        out[i] = 0.0f;
      }
    }
    return out;
  }

  private static boolean[] parseBoolList(String raw) {
    if (raw == null || raw.isBlank()) {
      return new boolean[0];
    }
    String[] parts = raw.split(",");
    boolean[] out = new boolean[parts.length];
    for (int i = 0; i < parts.length; i++) {
      String p = parts[i].trim();
      out[i] = "1".equals(p) || "true".equalsIgnoreCase(p);
    }
    return out;
  }

  private static void sendEmpty(HttpExchange exchange, int status) throws IOException {
    exchange.sendResponseHeaders(status, -1);
    exchange.close();
  }
}
