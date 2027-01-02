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

import it.gftblues.utils.FileUtils;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.java.games.input.Component;
import net.java.games.input.Controller;
import net.java.games.input.ControllerEnvironment;
import net.java.games.input.Event;
import net.java.games.input.EventQueue;

/**
 * Game controller manager wrapping JInput with low-CPU paced polling.
 * 
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class GameController {

  private static final Logger LOGGER = Logger.getLogger(GameController.class.getName());

  private static final long ACTIVE_POLL_INTERVAL_MS = 20L;
  private static final long IDLE_POLL_INTERVAL_MS = 250L;

  public enum Hatswitch { Left, Top, Right, Bottom }

  public static final String WIRELESS_GAMEPAD = "Wireless Gamepad";
  public static final String MS_XBOX_360_WIRELESS = "Controller (Xbox 360 Wireless Receiver for Windows)";
  public static final String MS_SIDEWINDER = "Microsoft® SideWinder® Plug & Play Game P";
  public static final String NINTENDO_SWITCH = "Joy-Con";
  public static final String MS_SIDEWINDER_FORCE_FEEDBACK_2 = "SideWinder Force Feedback 2 Joystick";

  public static final String COMPONENT_SLIDER = "Slider";
  public static final String COMPONENT_BUTTON = "Button";
  public static final String COMPONENT_HAT_SWITCH = "Hat Switch";
  public static final String COMPONENT_X_AXIS = "X Axis";
  public static final String COMPONENT_Y_AXIS = "Y Axis";
  public static final String COMPONENT_Z_ROTATION = "Z Rotation";
  public static final String COMPONENT_INC_SH = "INC_SH";
  public static final String COMPONENT_INC_SV = "INC_SV";
  public static final String COMPONENT_INC_EV = "INC_EV";
  public static final String COMPONENT_INC_WR = "INC_WR";
  public static final String COMPONENT_INC_WV = "INC_WV";

  private volatile Map<String, Controller> controllers = Collections.emptyMap();
  private volatile Map<String, Hatswitch> hatswitchBehaviours = Collections.emptyMap();
  private volatile String lastControllerName;
  private volatile BrowserGamepadBridge browserBridge;
  private volatile String browserControllerName;
  private volatile Runnable onControllersChanged;
  private boolean[] prevBrowserButtons = new boolean[0];
  private final List<GameControllerListener> listeners = new CopyOnWriteArrayList<>();

  private final AtomicBoolean running = new AtomicBoolean(true);
  private Thread pollingThread;

  public GameController() {
    loadLibraries();
    searchForControllers();
    initialize();
  }

  private void loadLibraries() {
    String osPlatform = System.getProperty("os.name", "");
    try {
      if (osPlatform.contains("Windows")) {
        FileUtils.loadJarDll("/lib/jinput-dx8_64.dll");
        FileUtils.loadJarDll("/lib/jinput-raw_64.dll");
      } else if (osPlatform.contains("Linux")) {
        FileUtils.loadJarDll("/lib/libjinput-linux64.so");
      } else {
        LOGGER.log(Level.WARNING, "Native JInput library not bundled for platform: {0}", osPlatform);
      }
    } catch (IOException | UnsatisfiedLinkError ex) {
      LOGGER.log(Level.WARNING, "Could not load bundled JInput native library", ex);
    }
  }

  private void initialize() {
    pollingThread = new Thread(() -> {
      while (running.get() && !Thread.currentThread().isInterrupted()) {
        try {
          if (!controllers.isEmpty()) {
            poll();
            Thread.sleep(ACTIVE_POLL_INTERVAL_MS);
          } else {
            Thread.sleep(IDLE_POLL_INTERVAL_MS);
          }
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          break;
        } catch (Exception ex) {
          LOGGER.log(Level.WARNING, "Error while polling game controllers", ex);
        }
      }
    }, "Pierin-oh-GameController");
    pollingThread.setDaemon(true);
    pollingThread.start();
  }

  /**
   * Stops the game controller polling thread and browser bridge cleanly.
   */
  public void shutdown() {
    running.set(false);
    stopBrowserBridge();
    if (pollingThread != null) {
      pollingThread.interrupt();
    }
  }

  public void setOnControllersChanged(Runnable callback) {
    this.onControllersChanged = callback;
  }

  public synchronized boolean startBrowserBridge() {
    return startBrowserBridge(BrowserGamepadBridge.DEFAULT_PORT);
  }

  public synchronized boolean startBrowserBridge(int port) {
    if (browserBridge != null && browserBridge.isRunning()) {
      return true;
    }
    BrowserGamepadBridge bridge = new BrowserGamepadBridge(port);
    bridge.setStateConsumer(this::handleBrowserGamepadState);
    try {
      bridge.start();
      this.browserBridge = bridge;
      this.prevBrowserButtons = new boolean[0];
      notifyControllersChanged();
      return true;
    } catch (IOException ex) {
      LOGGER.log(Level.WARNING, "Unable to start browser gamepad bridge on port " + port, ex);
      bridge.stop();
      return false;
    }
  }

  public synchronized void stopBrowserBridge() {
    if (browserBridge != null) {
      browserBridge.stop();
      browserBridge = null;
    }
    browserControllerName = null;
    prevBrowserButtons = new boolean[0];
    notifyControllersChanged();
  }

  public boolean isBrowserBridgeRunning() {
    BrowserGamepadBridge b = this.browserBridge;
    return b != null && b.isRunning();
  }

  public String getBrowserBridgeUrl() {
    BrowserGamepadBridge b = this.browserBridge;
    if (b != null && b.isRunning()) {
      return b.getUrl();
    }
    return "http://localhost:" + BrowserGamepadBridge.DEFAULT_PORT;
  }

  private void notifyControllersChanged() {
    Runnable cb = this.onControllersChanged;
    if (cb != null) {
      cb.run();
    }
  }

  private void handleBrowserGamepadState(BrowserGamepadBridge.GamepadState state) {
    String label = state.name + " [Browser]";
    if (!label.equals(this.browserControllerName)) {
      this.browserControllerName = label;
      notifyControllersChanged();
    }

    float[] axes = state.axes;
    boolean[] btns = state.buttons;

    if (state.incremental) {
      if (axes.length > 0 && Math.abs(axes[0]) > 0.25f) {
        fireAnalog(COMPONENT_INC_SH, -axes[0] * 5.0f);
      }
      if (axes.length > 1 && Math.abs(axes[1]) > 0.25f) {
        fireAnalog(COMPONENT_INC_SV, -axes[1] * 5.0f);
      }
      if (axes.length > 2 && Math.abs(axes[2]) > 0.25f) {
        fireAnalog(COMPONENT_INC_WR, axes[2] * 6.0f);
      }
      if (axes.length > 3 && Math.abs(axes[3]) > 0.25f) {
        fireAnalog(COMPONENT_INC_EV, -axes[3] * 5.0f);
      }
    } else {
      if (axes.length > 0) {
        fireAnalog(COMPONENT_X_AXIS, axes[0]);
      }
      if (axes.length > 1) {
        fireAnalog(COMPONENT_Y_AXIS, axes[1]);
      }
      if (axes.length > 2) {
        fireAnalog(COMPONENT_Z_ROTATION, axes[2]);
      }
      if (axes.length > 3) {
        float slider01 = Math.max(0.0f, Math.min(1.0f, (axes[3] + 1.0f) * 0.5f));
        fireAnalog(COMPONENT_SLIDER, slider01);
      }
    }

    // Extra buttons for elbow / wrist stepping (works great on 6-button SideWinder pads)
    if (btns.length > 2 && btns[2]) {
      fireAnalog(COMPONENT_INC_EV, -5.0f);
    }
    if (btns.length > 3 && btns[3]) {
      fireAnalog(COMPONENT_INC_EV, 5.0f);
    }
    if (btns.length > 4 && btns[4]) {
      fireAnalog(COMPONENT_INC_WR, -6.0f);
    }
    if (btns.length > 5 && btns[5]) {
      fireAnalog(COMPONENT_INC_WR, 6.0f);
    }
    if (btns.length > 6 && btns[6]) {
      fireAnalog(COMPONENT_INC_WV, -5.0f);
    }
    if (btns.length > 7 && btns[7]) {
      fireAnalog(COMPONENT_INC_WV, 5.0f);
    }

    // Edge-triggered digital buttons (Button 0 = Open Clamp, Button 1 = Close Clamp)
    for (int i = 0; i < btns.length; i++) {
      boolean prev = i < prevBrowserButtons.length && prevBrowserButtons[i];
      if (btns[i] != prev) {
        fireDigital("Button " + i, btns[i]);
      }
    }
    prevBrowserButtons = btns;
  }

  private void fireAnalog(String component, float value) {
    for (GameControllerListener listener : listeners) {
      listener.analogActionPerformed(component, value);
    }
  }

  private void fireDigital(String component, boolean value) {
    for (GameControllerListener listener : listeners) {
      listener.digitalActionPerformed(component, value);
    }
  }

  public Hatswitch getHatswitchBehaviour() {
    if (controllers.isEmpty() || lastControllerName == null) {
      return Hatswitch.Bottom;
    }
    return hatswitchBehaviours.getOrDefault(lastControllerName, Hatswitch.Bottom);
  }

  public void addListener(GameControllerListener listener) {
    if (listener != null) {
      listeners.add(listener);
    }
  }

  public void removeListener(GameControllerListener listener) {
    if (listener != null) {
      listeners.remove(listener);
    }
  }

  /**
   * Searches for connected controllers of type STICK, GAMEPAD, WHEEL and FINGERSTICK.
   */
  public final void searchForControllers() {
    Map<String, Controller> discovered = new HashMap<>();
    Map<String, Hatswitch> behaviours = new HashMap<>();
    String latestName = null;

    try {
      ControllerEnvironment env = createDefaultEnvironment();
      Controller[] foundControllers = env.getControllers();
      if (foundControllers != null) {
        for (Controller controller : foundControllers) {
          if (controller.getType() == Controller.Type.STICK
                  || controller.getType() == Controller.Type.GAMEPAD
                  || controller.getType() == Controller.Type.WHEEL
                  || controller.getType() == Controller.Type.FINGERSTICK
                  || (controller.getType() == Controller.Type.UNKNOWN
                  && controller.getName().startsWith("Nintendo RVL"))) {
            String systemControlName = controller.getName();
            String controllerName = String.format(
                    "%s %s %02d",
                    systemControlName,
                    controller.getType(),
                    controller.getPortNumber()
            );
            discovered.put(controllerName, controller);
            latestName = systemControlName;
            if (WIRELESS_GAMEPAD.equals(systemControlName)) {
              behaviours.put(systemControlName, Hatswitch.Top);
            } else if (NINTENDO_SWITCH.equals(systemControlName)) {
              behaviours.put(systemControlName, Hatswitch.Bottom);
            } else {
              behaviours.put(systemControlName, Hatswitch.Left);
            }
          }
        }
      }
    } catch (Throwable ex) {
      LOGGER.log(Level.WARNING, "Unable to scan JInput game controllers", ex);
    }

    this.controllers = Collections.unmodifiableMap(discovered);
    this.hatswitchBehaviours = Collections.unmodifiableMap(behaviours);
    this.lastControllerName = latestName;
  }

  public int getAxisValueInPercentage(float axisValue) {
    return (int) (((2 - (1 - axisValue)) * 100) / 2);
  }

  public void poll() {
    Map<String, Controller> current = this.controllers;
    Event event = new Event();
    for (Controller v : current.values()) {
      if (v.poll()) {
        EventQueue queue = v.getEventQueue();
        while (queue.getNextEvent(event)) {
          Component comp = event.getComponent();
          for (GameControllerListener listener : listeners) {
            if (comp.isAnalog()) {
              listener.analogActionPerformed(comp.getName(), event.getValue());
            } else {
              listener.digitalActionPerformed(comp.getName(), event.getValue() == 1.0f);
            }
          }
        }
      }
    }
  }

  public Set<String> getControllerNames() {
    Set<String> names = new LinkedHashSet<>(controllers.keySet());
    String bName = this.browserControllerName;
    if (bName != null && !bName.isBlank()) {
      names.add(bName);
    } else if (isBrowserBridgeRunning()) {
      names.add("Browser Gamepad Bridge (waiting for Chrome...)");
    }
    return Collections.unmodifiableSet(names);
  }

  private static ControllerEnvironment createDefaultEnvironment() {
    try {
      @SuppressWarnings("unchecked")
      Constructor<ControllerEnvironment> constructor = (Constructor<ControllerEnvironment>)
              Class.forName("net.java.games.input.DefaultControllerEnvironment")
                      .getDeclaredConstructors()[0];
      constructor.setAccessible(true);
      return constructor.newInstance();
    } catch (Throwable ex) {
      LOGGER.log(Level.FINE, "Falling back to default ControllerEnvironment", ex);
      return ControllerEnvironment.getDefaultEnvironment();
    }
  }
}
