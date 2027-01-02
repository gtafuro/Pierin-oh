package it.gftblues.sixdofarm;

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

import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link SixDOFArmConfiguration}.
 */
public class SixDOFArmConfigurationTest {

  @Test
  public void testPropertiesRoundTrip() {
    SixDOFArmConfiguration original = new SixDOFArmConfiguration();
    original.setGravity(3.721d);
    original.setBaseHeight(0.15d);
    original.setShoulderLength(0.12d);
    original.setElbowLength(0.11d);
    original.setClampLength(0.16d);
    original.setTimeBetweenCommands(250);
    original.setLogFilePathname("/tmp/pierin-oh.log");
    original.setOpencvClassifierPathname("/tmp/cascade.xml");
    original.setVideoSourceMode("BROWSER_BRIDGE");
    original.setVideoCameraIndex(1);
    original.setVideoStreamUrl("http://192.168.1.50:8080/video");
    original.setVideoBridgePort(8899);
    original.setGamepadInvertSH(true);
    original.setGamepadInvertSV(true);
    original.setGamepadInvertEV(false);
    original.setGamepadInvertWR(true);
    original.setGamepadInvertWV(false);
    original.setGamepadInvertClamp(true);
    original.setSerialPortName("ttyUSB0");
    original.setSerialDataRate(115200);
    original.setSerialDataBits(8);
    original.setSerialParity("None");
    original.setSerialStopBits(1);
    original.setSerialTimeout(2500);
    original.setSimulationMode(true);
    original.setGamepadEnabled(true);
    original.setWindowWidth(1100);
    original.setWindowHeight(760);
    original.setLastSelectedTab(2);
    original.setGeminiCliPath("/usr/local/bin/gemini");
    original.setGeminiModel("gemini-2.5-flash");
    original.setWorkspaceCalibration("100.00,100.00=-0.0600,0.2900;500.00,100.00=0.0600,0.2900;500.00,300.00=0.0600,0.2400;100.00,300.00=-0.0600,0.2400");

    Properties props = original.toProperties();
    SixDOFArmConfiguration restored = SixDOFArmConfiguration.fromProperties(props);

    assertEquals(3.721d, restored.getGravity(), 1e-6);
    assertEquals(0.15d, restored.getBaseHeight(), 1e-6);
    assertEquals(0.12d, restored.getShoulderLength(), 1e-6);
    assertEquals(0.11d, restored.getElbowLength(), 1e-6);
    assertEquals(0.16d, restored.getClampLength(), 1e-6);
    assertEquals(250, restored.getTimeBetweenCommands());
    assertEquals("/tmp/pierin-oh.log", restored.getLogFilePathname());
    assertEquals("/tmp/cascade.xml", restored.getOpencvClassifierPathname());
    assertEquals("BROWSER_BRIDGE", restored.getVideoSourceMode());
    assertEquals(1, restored.getVideoCameraIndex());
    assertEquals("http://192.168.1.50:8080/video", restored.getVideoStreamUrl());
    assertEquals(8899, restored.getVideoBridgePort());
    assertTrue(restored.isGamepadInvertSH());
    assertTrue(restored.isGamepadInvertSV());
    assertFalse(restored.isGamepadInvertEV());
    assertTrue(restored.isGamepadInvertWR());
    assertFalse(restored.isGamepadInvertWV());
    assertTrue(restored.isGamepadInvertClamp());
    assertEquals("ttyUSB0", restored.getSerialPortName());
    assertEquals(115200, restored.getSerialDataRate());
    assertEquals(8, restored.getSerialDataBits());
    assertEquals("None", restored.getSerialParity());
    assertEquals(1, restored.getSerialStopBits());
    assertEquals(2500, restored.getSerialTimeout());
    assertTrue(restored.isSimulationMode());
    assertTrue(restored.isGamepadEnabled());
    assertEquals(1100, restored.getWindowWidth());
    assertEquals(760, restored.getWindowHeight());
    assertEquals(2, restored.getLastSelectedTab());
    assertEquals("/usr/local/bin/gemini", restored.getGeminiCliPath());
    assertEquals("gemini-2.5-flash", restored.getGeminiModel());
    assertEquals(original.getWorkspaceCalibration(), restored.getWorkspaceCalibration());
  }

  @Test
  public void testCopyConstructorCopiesAllFields() {
    SixDOFArmConfiguration original = new SixDOFArmConfiguration();
    original.setTimeBetweenCommands(150);
    original.setLogFilePathname("/var/tmp/arm.log");

    SixDOFArmConfiguration copy = new SixDOFArmConfiguration(original);
    assertEquals(150, copy.getTimeBetweenCommands());
    assertEquals("/var/tmp/arm.log", copy.getLogFilePathname());
  }

  @Test
  public void testMalformedPropertiesFallbackToDefaults() {
    Properties props = new Properties();
    props.setProperty("gravity", "not-a-number");
    props.setProperty("timeBetweenCommands", "invalid");

    SixDOFArmConfiguration conf = SixDOFArmConfiguration.fromProperties(props);
    assertEquals(SixDOFArmConfiguration.EARTH_GRAVITY, conf.getGravity(), 1e-6);
    assertEquals(SixDOFArmConfiguration.DEFAULT_TIME_BETWEEN_COMMANDS, conf.getTimeBetweenCommands());
  }
}
