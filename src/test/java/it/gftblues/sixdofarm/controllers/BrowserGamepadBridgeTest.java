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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link BrowserGamepadBridge} and {@link GameController} bridge integration.
 */
public class BrowserGamepadBridgeTest {

  @Test
  public void testBridgeServesHtmlParsesStateAndReportsStatus() throws Exception {
    BrowserGamepadBridge bridge = new BrowserGamepadBridge(0);
    List<BrowserGamepadBridge.GamepadState> received = new CopyOnWriteArrayList<>();
    bridge.setStateConsumer(received::add);
    bridge.start();
    try {
      assertTrue(bridge.isRunning());
      String baseUrl = bridge.getUrl();
      HttpClient client = HttpClient.newHttpClient();

      HttpResponse<String> htmlResp = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
      );
      assertEquals(200, htmlResp.statusCode());
      assertTrue(htmlResp.body().contains("getGamepads"));
      assertTrue(htmlResp.body().contains("/state"));

      String payload = "name=Microsoft SideWinder Plug & Play Game Pad\n"
              + "mode=incremental\n"
              + "axes=-1.0,0.0\n"
              + "buttons=1,0,0,1,0,0\n";
      HttpResponse<Void> postResp = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/state"))
                      .header("Content-Type", "text/plain")
                      .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                      .build(),
              HttpResponse.BodyHandlers.discarding()
      );
      assertEquals(204, postResp.statusCode());
      assertEquals(1, received.size());
      BrowserGamepadBridge.GamepadState st = received.get(0);
      assertEquals("Microsoft SideWinder Plug & Play Game Pad", st.name);
      assertTrue(st.incremental);
      assertArrayEquals(new float[]{-1.0f, 0.0f}, st.axes, 1e-4f);
      assertArrayEquals(new boolean[]{true, false, false, true, false, false}, st.buttons);

      HttpResponse<String> statusResp = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/status")).GET().build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
      );
      assertEquals(200, statusResp.statusCode());
      assertTrue(statusResp.body().contains("SideWinder"));
      assertTrue(statusResp.body().contains("\"eventsReceived\":1"));
    } finally {
      bridge.stop();
    }
    assertFalse(bridge.isRunning());
  }

  @Test
  public void testGameControllerForwardsBrowserBridgeEventsToListeners() throws Exception {
    GameController gc = new GameController();
    List<String> analogEvents = new ArrayList<>();
    List<String> digitalEvents = new ArrayList<>();
    gc.addListener(new GameControllerListener() {
      @Override
      public void analogActionPerformed(String component, float value) {
        analogEvents.add(component + "=" + Math.round(value));
      }

      @Override
      public void digitalActionPerformed(String component, boolean value) {
        digitalEvents.add(component + "=" + value);
      }
    });

    try {
      assertTrue(gc.startBrowserBridge(0));
      HttpClient client = HttpClient.newHttpClient();
      String payload = "name=Microsoft SideWinder Plug & Play Game Pad\n"
              + "mode=incremental\n"
              + "axes=-1.0,1.0\n"
              + "buttons=1,0,0,0,1,0\n";
      HttpResponse<Void> resp = client.send(
              HttpRequest.newBuilder(URI.create(gc.getBrowserBridgeUrl() + "/state"))
                      .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                      .build(),
              HttpResponse.BodyHandlers.discarding()
      );
      assertEquals(204, resp.statusCode());

      assertTrue(gc.getControllerNames().contains("Microsoft SideWinder Plug & Play Game Pad [Browser]"));
      assertTrue(analogEvents.contains("INC_SH=5"));
      assertTrue(analogEvents.contains("INC_SV=-5"));
      assertTrue(analogEvents.contains("INC_WR=-6"));
      assertTrue(digitalEvents.contains("Button 0=true"));
    } finally {
      gc.shutdown();
    }
  }
}
