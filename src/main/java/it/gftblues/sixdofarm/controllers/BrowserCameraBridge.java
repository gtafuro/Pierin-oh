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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lightweight loopback-only HTTP bridge allowing a host browser (such as Chrome
 * on ChromeOS/Chromebook, where the built-in webcam is not exposed to the Linux
 * container) to stream JPEG frames to Pierin-oh! via {@code getUserMedia}.
 *
 * <p>Binds strictly to {@code 127.0.0.1} so it is only reachable from the local
 * machine, and uses latest-wins frame buffering so stale frames never pile up.</p>
 *
 * @since 2.0
 */
public class BrowserCameraBridge {

  public static final int DEFAULT_PORT = 8765;
  public static final int MAX_FRAME_BYTES = 2 * 1024 * 1024;

  private static final String BRIDGE_HTML =
          "<!DOCTYPE html>\n"
          + "<html lang=\"en\">\n"
          + "<head>\n"
          + "<meta charset=\"utf-8\">\n"
          + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n"
          + "<title>Pierin-oh! Camera Bridge</title>\n"
          + "<style>\n"
          + "  body{font-family:system-ui,-apple-system,sans-serif;background:#14171c;color:#e6edf3;"
          + "margin:0;padding:20px;display:flex;flex-direction:column;align-items:center;gap:14px}\n"
          + "  h1{margin:0;font-size:1.3rem}\n"
          + "  .card{background:#1d222a;border:1px solid #30363d;border-radius:10px;padding:16px;"
          + "max-width:680px;width:100%;box-sizing:border-box}\n"
          + "  video{width:100%;max-width:640px;border-radius:8px;background:#000;display:block;margin:0 auto}\n"
          + "  .controls{display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin-top:12px}\n"
          + "  select,button{padding:8px 12px;border-radius:6px;border:1px solid #444c56;background:#262c36;"
          + "color:#e6edf3;font-size:0.9rem;cursor:pointer}\n"
          + "  button.primary{background:#238636;border-color:#2ea043;font-weight:600}\n"
          + "  button.danger{background:#b62324;border-color:#da3633;font-weight:600}\n"
          + "  .status{font-size:0.9rem;color:#8b949e;margin-top:8px}\n"
          + "  .ok{color:#3fb950;font-weight:600}\n"
          + "  .err{color:#f85149;font-weight:600}\n"
          + "</style>\n"
          + "</head>\n"
          + "<body>\n"
          + "<h1>Pierin-oh! Browser Camera Bridge</h1>\n"
          + "<div class=\"card\">\n"
          + "  <video id=\"vid\" autoplay playsinline muted></video>\n"
          + "  <div class=\"controls\">\n"
          + "    <select id=\"camSelect\" title=\"Camera\"></select>\n"
          + "    <button id=\"toggleBtn\" class=\"primary\">Start Camera</button>\n"
          + "    <label><input type=\"checkbox\" id=\"mirrorChk\"> Mirror</label>\n"
          + "  </div>\n"
          + "  <div id=\"status\" class=\"status\">Click \"Start Camera\" (or grant camera permission) to stream frames to Pierin-oh!.</div>\n"
          + "</div>\n"
          + "<canvas id=\"cvs\" width=\"640\" height=\"480\" style=\"display:none\"></canvas>\n"
          + "<script>\n"
          + "const vid = document.getElementById('vid');\n"
          + "const cvs = document.getElementById('cvs');\n"
          + "const ctx = cvs.getContext('2d');\n"
          + "const camSelect = document.getElementById('camSelect');\n"
          + "const toggleBtn = document.getElementById('toggleBtn');\n"
          + "const mirrorChk = document.getElementById('mirrorChk');\n"
          + "const statusEl = document.getElementById('status');\n"
          + "let stream = null;\n"
          + "let streaming = false;\n"
          + "let sentCount = 0;\n"
          + "let fpsTimer = Date.now();\n"
          + "let fpsFrames = 0;\n"
          + "let currentFps = 0;\n"
          + "\n"
          + "function setStatus(msg, cls) {\n"
          + "  statusEl.textContent = msg;\n"
          + "  statusEl.className = 'status' + (cls ? ' ' + cls : '');\n"
          + "}\n"
          + "\n"
          + "async function populateCameras() {\n"
          + "  if (!navigator.mediaDevices || !navigator.mediaDevices.enumerateDevices) return;\n"
          + "  const devices = await navigator.mediaDevices.enumerateDevices();\n"
          + "  const cams = devices.filter(d => d.kind === 'videoinput');\n"
          + "  const prev = camSelect.value;\n"
          + "  camSelect.innerHTML = '';\n"
          + "  cams.forEach((c, idx) => {\n"
          + "    const opt = document.createElement('option');\n"
          + "    opt.value = c.deviceId;\n"
          + "    opt.textContent = c.label || ('Camera ' + (idx + 1));\n"
          + "    camSelect.appendChild(opt);\n"
          + "  });\n"
          + "  if (prev && cams.some(c => c.deviceId === prev)) camSelect.value = prev;\n"
          + "}\n"
          + "\n"
          + "async function startCamera() {\n"
          + "  stopCamera();\n"
          + "  try {\n"
          + "    const videoCfg = { width: { ideal: 640 }, height: { ideal: 480 } };\n"
          + "    if (camSelect.value) videoCfg.deviceId = { exact: camSelect.value };\n"
          + "    stream = await navigator.mediaDevices.getUserMedia({ video: videoCfg, audio: false });\n"
          + "    vid.srcObject = stream;\n"
          + "    await vid.play();\n"
          + "    await populateCameras();\n"
          + "    streaming = true;\n"
          + "    toggleBtn.textContent = 'Stop Camera';\n"
          + "    toggleBtn.className = 'danger';\n"
          + "    setStatus('Streaming to Pierin-oh!...', 'ok');\n"
          + "    pumpFrames();\n"
          + "  } catch (err) {\n"
          + "    setStatus('Camera error: ' + err.message, 'err');\n"
          + "  }\n"
          + "}\n"
          + "\n"
          + "function stopCamera() {\n"
          + "  streaming = false;\n"
          + "  if (stream) {\n"
          + "    stream.getTracks().forEach(t => t.stop());\n"
          + "    stream = null;\n"
          + "  }\n"
          + "  vid.srcObject = null;\n"
          + "  toggleBtn.textContent = 'Start Camera';\n"
          + "  toggleBtn.className = 'primary';\n"
          + "  setStatus('Stopped.', '');\n"
          + "}\n"
          + "\n"
          + "async function pumpFrames() {\n"
          + "  while (streaming) {\n"
          + "    if (vid.videoWidth > 0 && vid.videoHeight > 0) {\n"
          + "      const w = Math.min(640, vid.videoWidth);\n"
          + "      const h = Math.round(vid.videoHeight * (w / vid.videoWidth));\n"
          + "      if (cvs.width !== w || cvs.height !== h) { cvs.width = w; cvs.height = h; }\n"
          + "      ctx.save();\n"
          + "      if (mirrorChk.checked) { ctx.translate(w, 0); ctx.scale(-1, 1); }\n"
          + "      ctx.drawImage(vid, 0, 0, w, h);\n"
          + "      ctx.restore();\n"
          + "      const blob = await new Promise(res => cvs.toBlob(res, 'image/jpeg', 0.78));\n"
          + "      if (blob && streaming) {\n"
          + "        try {\n"
          + "          const resp = await fetch('/frame', { method: 'POST', headers: { 'Content-Type': 'image/jpeg' }, body: blob });\n"
          + "          if (!resp.ok) throw new Error('HTTP ' + resp.status);\n"
          + "          sentCount++;\n"
          + "          fpsFrames++;\n"
          + "          const now = Date.now();\n"
          + "          if (now - fpsTimer >= 1000) {\n"
          + "            currentFps = fpsFrames;\n"
          + "            fpsFrames = 0;\n"
          + "            fpsTimer = now;\n"
          + "            setStatus('Streaming to Pierin-oh! (' + w + 'x' + h + ', ' + currentFps + ' fps, frames: ' + sentCount + ')', 'ok');\n"
          + "          }\n"
          + "        } catch (err) {\n"
          + "          setStatus('Pierin-oh! bridge disconnected (press Play in Pierin-oh! and retry).', 'err');\n"
          + "          await new Promise(r => setTimeout(r, 500));\n"
          + "        }\n"
          + "      }\n"
          + "    }\n"
          + "    await new Promise(r => setTimeout(r, 50));\n"
          + "  }\n"
          + "}\n"
          + "\n"
          + "toggleBtn.addEventListener('click', () => streaming ? stopCamera() : startCamera());\n"
          + "camSelect.addEventListener('change', () => { if (streaming) startCamera(); });\n"
          + "populateCameras().then(() => startCamera());\n"
          + "</script>\n"
          + "</body>\n"
          + "</html>\n";

  private final int requestedPort;
  private HttpServer server;
  private ExecutorService executor;
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final AtomicReference<byte[]> latestFrame = new AtomicReference<>(null);
  private final AtomicLong frameSequence = new AtomicLong(0L);
  private final Object frameLock = new Object();

  public BrowserCameraBridge() {
    this(DEFAULT_PORT);
  }

  public BrowserCameraBridge(int port) {
    this.requestedPort = port;
  }

  /**
   * Starts the local HTTP bridge bound strictly to {@code 127.0.0.1}.
   */
  public synchronized void start() throws IOException {
    if (running.get()) {
      return;
    }
    InetSocketAddress bindAddr = new InetSocketAddress(InetAddress.getLoopbackAddress(), requestedPort);
    server = HttpServer.create(bindAddr, 0);
    server.createContext("/", this::handleRoot);
    server.createContext("/frame", this::handleFrame);
    server.createContext("/status", this::handleStatus);
    executor = Executors.newFixedThreadPool(2, r -> {
      Thread t = new Thread(r, "Pierin-oh-CameraBridge");
      t.setDaemon(true);
      return t;
    });
    server.setExecutor(executor);
    running.set(true);
    server.start();
  }

  /**
   * Stops the HTTP bridge and unblocks any thread waiting for frames.
   */
  public synchronized void stop() {
    running.set(false);
    synchronized (frameLock) {
      frameLock.notifyAll();
    }
    if (server != null) {
      server.stop(0);
      server = null;
    }
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
    latestFrame.set(null);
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

  public long getFramesReceived() {
    return frameSequence.get();
  }

  /**
   * Waits up to {@code timeoutMs} for a frame newer than {@code lastSeq}.
   *
   * @param lastSeq Sequence number of the previously processed frame.
   * @param timeoutMs Maximum wait time in milliseconds.
   * @param outSeq Optional 1-element array receiving the sequence number of the returned frame.
   * @return The latest JPEG bytes, or {@code null} if timed out or stopped.
   */
  public byte[] waitForNextFrame(long lastSeq, long timeoutMs, long[] outSeq) throws InterruptedException {
    long deadline = System.currentTimeMillis() + Math.max(1L, timeoutMs);
    synchronized (frameLock) {
      while (running.get() && frameSequence.get() <= lastSeq) {
        long remaining = deadline - System.currentTimeMillis();
        if (remaining <= 0L) {
          return null;
        }
        frameLock.wait(remaining);
      }
      if (!running.get()) {
        return null;
      }
      long seq = frameSequence.get();
      byte[] data = latestFrame.get();
      if (data != null && outSeq != null && outSeq.length > 0) {
        outSeq[0] = seq;
      }
      return data;
    }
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
    String json = String.format("{\"running\":%b,\"framesReceived\":%d}", running.get(), frameSequence.get());
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(200, body.length);
    try (OutputStream os = exchange.getResponseBody()) {
      os.write(body);
    }
  }

  private void handleFrame(HttpExchange exchange) throws IOException {
    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendEmpty(exchange, 405);
      return;
    }
    byte[] bytes;
    try (InputStream is = exchange.getRequestBody()) {
      ByteArrayOutputStream baos = new ByteArrayOutputStream(32768);
      byte[] buf = new byte[8192];
      int total = 0;
      int n;
      while ((n = is.read(buf)) != -1) {
        total += n;
        if (total > MAX_FRAME_BYTES) {
          sendEmpty(exchange, 413);
          return;
        }
        baos.write(buf, 0, n);
      }
      bytes = baos.toByteArray();
    }
    if (bytes.length == 0) {
      sendEmpty(exchange, 400);
      return;
    }
    synchronized (frameLock) {
      latestFrame.set(bytes);
      frameSequence.incrementAndGet();
      frameLock.notifyAll();
    }
    sendEmpty(exchange, 204);
  }

  private static void sendEmpty(HttpExchange exchange, int status) throws IOException {
    exchange.sendResponseHeaders(status, -1);
    exchange.close();
  }
}
