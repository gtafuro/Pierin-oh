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
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link BrowserCameraBridge}.
 */
public class BrowserCameraBridgeTest {

  @Test
  public void testServesHtmlReceivesFramesAndReportsStatus() throws Exception {
    BrowserCameraBridge bridge = new BrowserCameraBridge(0);
    bridge.start();
    try {
      assertTrue(bridge.isRunning());
      assertTrue(bridge.getPort() > 0);
      String baseUrl = bridge.getUrl();
      assertTrue(baseUrl.startsWith("http://localhost:"));

      HttpClient client = HttpClient.newHttpClient();

      // GET / should return HTML page using getUserMedia and posting to /frame
      HttpResponse<String> rootResp = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/")).GET().build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
      );
      assertEquals(200, rootResp.statusCode());
      assertTrue(rootResp.body().contains("getUserMedia"));
      assertTrue(rootResp.body().contains("/frame"));

      // POST /frame with sample JPEG payload
      byte[] fakeJpeg1 = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};
      HttpResponse<Void> post1 = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/frame"))
                      .header("Content-Type", "image/jpeg")
                      .POST(HttpRequest.BodyPublishers.ofByteArray(fakeJpeg1))
                      .build(),
              HttpResponse.BodyHandlers.discarding()
      );
      assertEquals(204, post1.statusCode());

      // Latest-wins: posting a second frame before reading overwrites the first
      byte[] fakeJpeg2 = new byte[]{(byte) 0xFF, (byte) 0xD8, 9, 8, 7, 6, (byte) 0xFF, (byte) 0xD9};
      HttpResponse<Void> post2 = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/frame"))
                      .header("Content-Type", "image/jpeg")
                      .POST(HttpRequest.BodyPublishers.ofByteArray(fakeJpeg2))
                      .build(),
              HttpResponse.BodyHandlers.discarding()
      );
      assertEquals(204, post2.statusCode());

      long[] seqOut = new long[1];
      byte[] received = bridge.waitForNextFrame(0L, 1000L, seqOut);
      assertNotNull(received);
      assertArrayEquals(fakeJpeg2, received);
      assertEquals(2L, seqOut[0]);
      assertEquals(2L, bridge.getFramesReceived());

      // GET /status should report running and framesReceived
      HttpResponse<String> statusResp = client.send(
              HttpRequest.newBuilder(URI.create(baseUrl + "/status")).GET().build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
      );
      assertEquals(200, statusResp.statusCode());
      assertTrue(statusResp.body().contains("\"running\":true"));
      assertTrue(statusResp.body().contains("\"framesReceived\":2"));
    } finally {
      bridge.stop();
    }
    assertFalse(bridge.isRunning());
  }

  @Test
  public void testEmptyFrameRejectedWithBadRequest() throws Exception {
    BrowserCameraBridge bridge = new BrowserCameraBridge(0);
    bridge.start();
    try {
      HttpClient client = HttpClient.newHttpClient();
      HttpResponse<Void> resp = client.send(
              HttpRequest.newBuilder(URI.create(bridge.getUrl() + "/frame"))
                      .POST(HttpRequest.BodyPublishers.noBody())
                      .build(),
              HttpResponse.BodyHandlers.discarding()
      );
      assertEquals(400, resp.statusCode());
      assertEquals(0L, bridge.getFramesReceived());
    } finally {
      bridge.stop();
    }
  }
}
