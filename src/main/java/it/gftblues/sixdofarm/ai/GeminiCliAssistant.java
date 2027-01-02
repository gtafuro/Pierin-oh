package it.gftblues.sixdofarm.ai;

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
import it.gftblues.sixdofarm.PierinhoLanguage;
import it.gftblues.sixdofarm.vision.WorkspaceCalibrator;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bridges natural-language user instructions (and optional camera snapshots)
 * to the local {@code gemini} CLI in headless read-only mode, translating the
 * request into verified <strong>Pierin-oh! Script 2.0</strong> ({@code .piho})
 * code.
 *
 * <p>All inverse kinematics, pixel-to-world homography conversion ({@code px(u,v,z)}),
 * and trajectory collision checks remain strictly deterministic in Java.</p>
 *
 * @since 2.0
 */
public class GeminiCliAssistant {

  public static final long DEFAULT_TIMEOUT_SECONDS = 90L;

  private static final Pattern CODE_FENCE_PATTERN = Pattern.compile(
          "```(?:[a-zA-Z0-9_-]*)\\s*\\r?\\n([\\s\\S]*?)```"
  );

  public static final class CommandResult {
    public final int exitCode;
    public final String stdout;
    public final String stderr;

    public CommandResult(int exitCode, String stdout, String stderr) {
      this.exitCode = exitCode;
      this.stdout = stdout != null ? stdout : "";
      this.stderr = stderr != null ? stderr : "";
    }
  }

  @FunctionalInterface
  public interface CommandRunner {
    CommandResult run(List<String> command, Path workingDir, long timeoutSeconds)
            throws IOException, InterruptedException;
  }

  public static final class AssistantResult {
    private final boolean cliSucceeded;
    private final String script;
    private final PierinhoLanguage.VerificationResult verification;
    private final String errorMessage;
    private final boolean retried;

    public AssistantResult(
            boolean cliSucceeded,
            String script,
            PierinhoLanguage.VerificationResult verification,
            String errorMessage,
            boolean retried
    ) {
      this.cliSucceeded = cliSucceeded;
      this.script = script != null ? script : "";
      this.verification = verification;
      this.errorMessage = errorMessage;
      this.retried = retried;
    }

    public boolean isCliSucceeded() {
      return cliSucceeded;
    }

    public boolean isReadyToRun() {
      return cliSucceeded && verification != null && verification.isValid() && !script.isBlank();
    }

    public String getScript() {
      return script;
    }

    public PierinhoLanguage.VerificationResult getVerification() {
      return verification;
    }

    public String getErrorMessage() {
      return errorMessage;
    }

    public boolean wasRetried() {
      return retried;
    }
  }

  private final CommandRunner runner;
  private volatile String configuredCliPath;
  private volatile String model;
  private volatile long timeoutSeconds;

  public GeminiCliAssistant() {
    this(GeminiCliAssistant::executeProcess, "", "", DEFAULT_TIMEOUT_SECONDS);
  }

  public GeminiCliAssistant(CommandRunner runner, String configuredCliPath, String model, long timeoutSeconds) {
    this.runner = runner != null ? runner : GeminiCliAssistant::executeProcess;
    this.configuredCliPath = configuredCliPath != null ? configuredCliPath.trim() : "";
    this.model = model != null ? model.trim() : "";
    this.timeoutSeconds = Math.max(10L, timeoutSeconds);
  }

  public String getConfiguredCliPath() {
    return configuredCliPath;
  }

  public void setConfiguredCliPath(String configuredCliPath) {
    this.configuredCliPath = configuredCliPath != null ? configuredCliPath.trim() : "";
  }

  public String getModel() {
    return model;
  }

  public void setModel(String model) {
    this.model = model != null ? model.trim() : "";
  }

  /**
   * Resolves the {@code gemini} CLI executable, checking explicit config first
   * and then common install locations (including {@code ~/.npm-global/bin/gemini}).
   */
  public static String resolveExecutable(String configuredPath) {
    if (configuredPath != null && !configuredPath.isBlank()) {
      return configuredPath.trim();
    }
    String home = System.getProperty("user.home", "");
    List<Path> candidates = new ArrayList<>();
    if (!home.isBlank()) {
      candidates.add(Path.of(home, ".npm-global", "bin", "gemini"));
      candidates.add(Path.of(home, ".local", "bin", "gemini"));
    }
    candidates.add(Path.of("/usr/local/bin/gemini"));
    candidates.add(Path.of("/usr/bin/gemini"));
    for (Path p : candidates) {
      if (Files.isExecutable(p)) {
        return p.toAbsolutePath().toString();
      }
    }
    return "gemini";
  }

  /**
   * Generates a Pierin-oh! Script 2.0 program from natural language and verifies
   * it deterministically (retrying once with verification feedback if needed).
   */
  public AssistantResult generateAndVerify(
          String userInstruction,
          ArmPose currentPose,
          double[] currentXyz,
          Map<String, Double> sensorReadings,
          Path snapshotPath,
          int imageWidth,
          int imageHeight,
          WorkspaceCalibrator calibrator,
          Function<String, PierinhoLanguage.VerificationResult> verifier
  ) {
    if (userInstruction == null || userInstruction.isBlank()) {
      return new AssistantResult(false, "", null, "Please enter an instruction for the arm.", false);
    }

    String prompt = buildPrompt(
            userInstruction, currentPose, currentXyz, sensorReadings,
            snapshotPath, imageWidth, imageHeight, calibrator
    );
    AssistantResult first = invokeAndVerify(prompt, snapshotPath, calibrator, verifier, false);
    if (!first.isCliSucceeded() || first.isReadyToRun()) {
      return first;
    }

    // One automatic self-correction pass feeding exact deterministic verifier errors back to Gemini
    String retryPrompt = buildRetryPrompt(
            userInstruction, first.getScript(), first.getVerification().getErrors(), calibrator
    );
    return invokeAndVerify(retryPrompt, snapshotPath, calibrator, verifier, true);
  }

  private AssistantResult invokeAndVerify(
          String prompt,
          Path snapshotPath,
          WorkspaceCalibrator calibrator,
          Function<String, PierinhoLanguage.VerificationResult> verifier,
          boolean isRetry
  ) {
    String exe = resolveExecutable(configuredCliPath);
    List<String> cmd = new ArrayList<>();
    cmd.add(exe);
    if (model != null && !model.isBlank() && !"default".equalsIgnoreCase(model)) {
      cmd.add("-m");
      cmd.add(model);
    }
    cmd.add("--skip-trust");
    cmd.add("--approval-mode");
    cmd.add("plan");
    cmd.add("-o");
    cmd.add("text");
    if (snapshotPath != null && snapshotPath.getParent() != null) {
      cmd.add("--include-directories");
      cmd.add(snapshotPath.getParent().toAbsolutePath().toString());
    }
    cmd.add("-p");
    cmd.add(prompt);

    Path workDir;
    if (snapshotPath != null && snapshotPath.getParent() != null) {
      workDir = snapshotPath.getParent();
    } else {
      workDir = Path.of(System.getProperty("java.io.tmpdir", "/tmp"), "pierinoh-snapshots");
      try {
        Files.createDirectories(workDir);
      } catch (IOException ignored) {
        workDir = Path.of(System.getProperty("user.dir", "."));
      }
    }

    try {
      CommandResult res = runner.run(cmd, workDir, timeoutSeconds);
      if (res.exitCode != 0) {
        String detail = !res.stderr.isBlank() ? res.stderr.trim() : res.stdout.trim();
        return new AssistantResult(
                false, "", null,
                "Gemini CLI failed (exit " + res.exitCode + "): " + detail,
                isRetry
        );
      }
      String extracted = extractScript(res.stdout);
      if (extracted.isBlank()) {
        return new AssistantResult(
                false, "", null,
                "Gemini CLI returned no Pierin-oh! script.",
                isRetry
        );
      }
      String resolved = calibrator != null ? calibrator.resolvePixelCalls(extracted) : extracted;
      PierinhoLanguage.VerificationResult verification = verifier != null
              ? verifier.apply(resolved)
              : null;
      String err = (verification != null && !verification.isValid())
              ? String.join("\n", verification.getErrors())
              : null;
      return new AssistantResult(true, resolved, verification, err, isRetry);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return new AssistantResult(false, "", null, "Gemini CLI request was cancelled.", isRetry);
    } catch (IOException ex) {
      return new AssistantResult(
              false, "", null,
              "Unable to run Gemini CLI (" + exe + "): " + ex.getMessage(),
              isRetry
      );
    }
  }

  /**
   * Builds the system + context prompt describing Pierin-oh! Script 2.0,
   * workspace geometry, current pose, and optional camera snapshot.
   */
  public static String buildPrompt(
          String userInstruction,
          ArmPose pose,
          double[] xyz,
          Map<String, Double> sensors,
          Path snapshotPath,
          int imgWidth,
          int imgHeight,
          WorkspaceCalibrator calibrator
  ) {
    StringBuilder sb = new StringBuilder();
    sb.append("You are generating a safe robotic arm program in Pierin-oh! Script 2.0 (.piho).\n");
    sb.append("Return ONLY a single fenced code block (```piho ... ```) with valid Pierin-oh! Script 2.0 code and brief // comments. No prose outside the code block.\n\n");

    sb.append("LANGUAGE RULES (Pierin-oh! Script 2.0):\n");
    sb.append("- Variables/constants: let x = 10, const SAFE_Z = 0.28\n");
    sb.append("- Control flow: if (...) { ... } else { ... }, while (...) { ... }, for (let i = 0; i < n; i += 1) { ... }, for (let item in list) { ... }, repeat (n) { ... }\n");
    sb.append("- Functions: fn name(a, b) { ... return val }\n");
    sb.append("- Types: numbers, booleans, strings, lists [...], vec3(x, y, z) (meters), pose(sh, sv, ev, wr, wv, cs)\n");
    sb.append("- Arm API:\n");
    sb.append("  arm.home(), arm.park(), arm.relax(), arm.stop(), arm.speed(1..100)\n");
    sb.append("  arm.sh(-90..90), arm.sv(-90..90), arm.ev(-90..90), arm.wr(-90..90), arm.wv(-90..90)\n");
    sb.append("  arm.open(), arm.close(), arm.clamp(20..90)\n");
    sb.append("  arm.move(sh, sv, ev, wr, wv, cs) or arm.move(pose)\n");
    sb.append("  arm.goto(vec3(x, y, z), pitchDeg) or arm.goto(x, y, z, pitchDeg)\n");
    sb.append("  wait(ms), print(...), sensor.read(name, default), sensor.exists(name), wait_until(cond, timeoutMs)\n");
    sb.append("- Math (degrees): abs, min, max, clamp, sin, cos, tan, sqrt, hypot, round, floor, ceil, len, range\n\n");

    sb.append("SAFE REACHABLE CARTESIAN WORKSPACE (default 6-DOF arm):\n");
    sb.append("- Frame: +X right, +Y forward, +Z up from table; pitch = 90 is horizontal clamp.\n");
    sb.append("- Always start with arm.speed(70) and arm.home() unless moving incrementally from current pose.\n");
    sb.append("- Guaranteed collision-free & reachable zone at pitch = 90:\n");
    sb.append("  x in [-0.06, +0.06] m, y in [0.25, 0.28] m, z in [0.24, 0.28] m (approach at z=0.28, pick/place at z=0.24).\n");
    sb.append("- Never command joint angles that push the clamp below the table (z <= 0.01 m) or into the base.\n\n");

    if (pose != null) {
      sb.append(String.format(Locale.US,
              "CURRENT ARM POSE: pose(sh=%d, sv=%d, ev=%d, wr=%d, wv=%d, cs=%d)\n",
              pose.getShoulderHorizontal(), pose.getShoulderVertical(), pose.getElbowVertical(),
              pose.getWristRotation(), pose.getWristVertical(), pose.getClamp()));
    }
    if (xyz != null && xyz.length == 3) {
      sb.append(String.format(Locale.US,
              "CURRENT TIP POSITION: vec3(%.3f, %.3f, %.3f)\n", xyz[0], xyz[1], xyz[2]));
    }
    if (sensors != null && !sensors.isEmpty()) {
      sb.append("LIVE SENSORS: ").append(sensors).append('\n');
    }

    if (snapshotPath != null) {
      sb.append("\nCAMERA SNAPSHOT ATTACHED: @").append(snapshotPath.toAbsolutePath()).append('\n');
      if (imgWidth > 0 && imgHeight > 0) {
        sb.append(String.format(Locale.US,
                "Snapshot resolution: %dx%d pixels (u=0..%d left-to-right, v=0..%d top-to-bottom).\n",
                imgWidth, imgHeight, imgWidth, imgHeight));
      }
      if (calibrator != null) {
        sb.append("WORKSPACE CALIBRATION IS ACTIVE:\n");
        sb.append("- To target an object visible at pixel (u, v) in the attached snapshot, write px(u, v, z) ");
        sb.append("(e.g. arm.goto(px(320, 240, 0.24), 90)). Pierin-oh! will deterministically convert px(u, v, z) to vec3(x, y, z).\n");
        sb.append("- Use SAFE_Z = 0.28 for approach/lift and PICK_Z = 0.24 for grabbing.\n");
      } else {
        sb.append("Workspace 4-point table calibration is NOT set yet; estimate relative positions safely inside x in [-0.06, 0.06], y = 0.27, z in [0.24, 0.28].\n");
      }
    }

    sb.append("\nUSER REQUEST:\n").append(userInstruction.trim()).append('\n');
    return sb.toString();
  }

  private static String buildRetryPrompt(
          String userInstruction,
          String previousScript,
          List<String> errors,
          WorkspaceCalibrator calibrator
  ) {
    StringBuilder sb = new StringBuilder();
    sb.append("The Pierin-oh! Script 2.0 code you generated failed deterministic verification.\n");
    sb.append("Fix ALL errors below and return ONLY a single ```piho ... ``` code block.\n\n");
    sb.append("VERIFICATION ERRORS:\n");
    for (String err : errors) {
      sb.append("- ").append(err).append('\n');
    }
    sb.append("\nREMINDER: Safe reachable zone at pitch = 90 is x in [-0.06, 0.06], y in [0.25, 0.28], z in [0.24, 0.28]. ");
    sb.append("Joint angles must be in [-90, 90] and clamp in [20, 90].\n");
    if (calibrator != null) {
      sb.append("Keep any coordinates within the reachable workspace.\n");
    }
    sb.append("\nORIGINAL USER REQUEST:\n").append(userInstruction.trim()).append('\n');
    sb.append("\nPREVIOUS SCRIPT:\n```piho\n").append(previousScript).append("\n```\n");
    return sb.toString();
  }

  /**
   * Extracts a Pierin-oh! script from fenced markdown output or raw text.
   */
  public static String extractScript(String rawOutput) {
    if (rawOutput == null || rawOutput.isBlank()) {
      return "";
    }
    Matcher m = CODE_FENCE_PATTERN.matcher(rawOutput);
    if (m.find()) {
      return m.group(1).trim();
    }
    return rawOutput.trim();
  }

  private static CommandResult executeProcess(List<String> command, Path workingDir, long timeoutSeconds)
          throws IOException, InterruptedException {
    ProcessBuilder pb = new ProcessBuilder(command);
    pb.environment().put("GEMINI_CLI_TRUST_WORKSPACE", "true");
    if (workingDir != null && Files.isDirectory(workingDir)) {
      pb.directory(workingDir.toFile());
    }
    Process proc = pb.start();
    StringBuilder out = new StringBuilder();
    StringBuilder err = new StringBuilder();

    Thread outReader = new Thread(() -> readStream(proc.getInputStream(), out), "GeminiCli-stdout");
    Thread errReader = new Thread(() -> readStream(proc.getErrorStream(), err), "GeminiCli-stderr");
    outReader.setDaemon(true);
    errReader.setDaemon(true);
    outReader.start();
    errReader.start();

    boolean finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS);
    if (!finished) {
      proc.destroyForcibly();
      outReader.join(500L);
      errReader.join(500L);
      return new CommandResult(-1, out.toString(), "Timed out after " + timeoutSeconds + "s");
    }
    outReader.join(1000L);
    errReader.join(1000L);
    return new CommandResult(proc.exitValue(), out.toString(), err.toString());
  }

  private static void readStream(java.io.InputStream is, StringBuilder target) {
    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
      String line;
      while ((line = br.readLine()) != null) {
        if (target.length() > 0) {
          target.append('\n');
        }
        target.append(line);
      }
    } catch (IOException ignored) {
      // Stream closed on process exit
    }
  }
}
