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

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortDataListener;
import com.fazecast.jSerialComm.SerialPortEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Serial communicator for governing and receiving data from the robotic arm.
 * 
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class SerialCommunicator implements SerialPortDataListener {

  public static final int[] PORT_SPEEDS = {
    75, 110, 300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200
  };

  public static final int[] DATA_BITS = {
    5, 6, 7, 8
  };

  public enum Parity {
    Even, Mark, None, Odd, Space
  }

  public static final int[] STOP_BIT = {
    1, 2
  };

  private Map<String, SerialPort> serialPorts = new HashMap<>();
  private volatile SerialPort serialPort = null;
  private volatile String usedPortName = null;
  private int timeOut = 2000;
  private int dataRate = 115200;
  private Parity parity = Parity.None;
  private int dataBit = 8;
  private int stopBit = SerialPort.ONE_STOP_BIT;
  private volatile boolean connected = false;

  private final Set<SerialCommunicatorListener> listeners = new CopyOnWriteArraySet<>();

  public SerialCommunicator() {
    getPortList();
  }

  public void addListener(SerialCommunicatorListener listener) {
    if (listener != null) {
      listeners.add(listener);
    }
  }

  public void removeListener(SerialCommunicatorListener listener) {
    if (listener != null) {
      listeners.remove(listener);
    }
  }

  public final synchronized List<String> getPortList() {
    SerialPort[] sports = SerialPort.getCommPorts();
    if (sports != null) {
      serialPorts = new HashMap<>(sports.length);
      for (SerialPort sport : sports) {
        serialPorts.put(sport.getSystemPortName(), sport);
      }
      if (usedPortName != null) {
        if (!serialPorts.isEmpty() && !serialPorts.containsKey(usedPortName)) {
          usedPortName = getFirstSerial();
        }
      } else {
        usedPortName = getFirstSerial();
      }
    } else {
      serialPorts = new HashMap<>();
    }
    return new ArrayList<>(serialPorts.keySet());
  }

  private String getFirstSerial() {
    if (serialPorts.isEmpty()) {
      return null;
    }
    // Prefer real USB/Arduino serial devices over dummy Linux ttyS* ports
    for (String name : serialPorts.keySet()) {
      if (name != null && (name.startsWith("ttyUSB") || name.startsWith("ttyACM")
              || name.startsWith("cu.usb") || name.startsWith("COM"))) {
        return name;
      }
    }
    return serialPorts.keySet().iterator().next();
  }

  public void writeToPort(String command) {
    SerialPort port = this.serialPort;
    if (connected && port != null) {
      byte[] payload = command.getBytes(StandardCharsets.UTF_8);
      port.writeBytes(payload, payload.length);
    } else {
      notifyListenersError("ERROR_NOT_YET_CONNECTED");
    }
  }

  public void writeToPort(int command) {
    SerialPort port = this.serialPort;
    if (connected && port != null) {
      byte[] payload = new byte[]{(byte) command};
      port.writeBytes(payload, payload.length);
    } else {
      notifyListenersError("ERROR_NOT_YET_CONNECTED");
    }
  }

  private void notifyListenersError(String error) {
    for (SerialCommunicatorListener listener : listeners) {
      listener.notifyError(error);
    }
  }

  public synchronized void connect() throws IOException {
    close();
    SerialPort candidate = usedPortName != null ? serialPorts.get(usedPortName) : null;
    if (candidate == null) {
      throw new IOException("Serial port not found: " + usedPortName);
    }
    if (!candidate.openPort()) {
      throw new IOException("Failed to open serial port: " + usedPortName);
    }

    int db;
    switch (dataBit) {
      case 5:
      case 6:
      case 7:
      case 8:
        db = dataBit;
        break;
      default:
        db = 8;
        break;
    }

    int sb;
    switch (stopBit) {
      case 1:
        sb = SerialPort.ONE_STOP_BIT;
        break;
      case 3:
        sb = SerialPort.ONE_POINT_FIVE_STOP_BITS;
        break;
      case 2:
      default:
        sb = SerialPort.TWO_STOP_BITS;
        break;
    }

    int p;
    switch (parity) {
      case Even:
        p = SerialPort.EVEN_PARITY;
        break;
      case Mark:
        p = SerialPort.MARK_PARITY;
        break;
      case Odd:
        p = SerialPort.ODD_PARITY;
        break;
      case Space:
        p = SerialPort.SPACE_PARITY;
        break;
      case None:
      default:
        p = SerialPort.NO_PARITY;
        break;
    }

    candidate.setComPortParameters(dataRate, db, sb, p);
    candidate.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING, timeOut, timeOut);
    candidate.addDataListener(this);

    this.serialPort = candidate;
    this.connected = true;
  }

  public synchronized void close() {
    if (serialPort != null) {
      serialPort.removeDataListener();
      serialPort.closePort();
      serialPort = null;
    }
    connected = false;
  }

  public String getComPortName() {
    return usedPortName;
  }

  public void setComPortName(String comPortName) {
    this.usedPortName = comPortName;
  }

  public int getTimeOut() {
    return timeOut;
  }

  public void setTimeOut(int timeOut) {
    this.timeOut = timeOut;
  }

  public int getDataRate() {
    return dataRate;
  }

  public void setDataRate(int dataRate) {
    this.dataRate = dataRate;
  }

  public Parity getParity() {
    return parity;
  }

  public void setParity(Parity parity) {
    this.parity = parity;
  }

  public int getDataBit() {
    return dataBit;
  }

  public void setDataBit(int dataBit) {
    this.dataBit = dataBit;
  }

  public int getStopBit() {
    return stopBit;
  }

  public void setStopBit(int stopBit) {
    this.stopBit = stopBit;
  }

  public boolean isConnected() {
    return connected;
  }

  @Override
  public int getListeningEvents() {
    return SerialPort.LISTENING_EVENT_DATA_AVAILABLE;
  }

  @Override
  public void serialEvent(SerialPortEvent spe) {
    if (spe.getEventType() != SerialPort.LISTENING_EVENT_DATA_AVAILABLE) {
      return;
    }
    SerialPort port = this.serialPort;
    if (port == null) {
      return;
    }
    int dataSize = port.bytesAvailable();
    if (dataSize <= 0) {
      return;
    }
    byte[] payload = new byte[dataSize];
    int numRead = port.readBytes(payload, dataSize);
    if (numRead <= 0) {
      return;
    }
    String data = new String(payload, 0, numRead, StandardCharsets.UTF_8);
    for (SerialCommunicatorListener listener : listeners) {
      listener.notifyMessage(data);
    }
  }
}
