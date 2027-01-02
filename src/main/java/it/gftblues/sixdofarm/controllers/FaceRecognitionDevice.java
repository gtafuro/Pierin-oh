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

import it.gftblues.sixdofarm.Dimension;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import nu.pattern.OpenCV;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfRect;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.CascadeClassifier;
import org.opencv.objdetect.FaceDetectorYN;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Class based on OpenCV that tracks faces from either:
 * <ul>
 *   <li>A local/external USB camera ({@link VideoSourceMode#LOCAL_CAMERA})</li>
 *   <li>The loopback {@link BrowserCameraBridge} ({@link VideoSourceMode#BROWSER_BRIDGE}),
 *       enabling built-in Chromebook webcams via Chrome's {@code getUserMedia}</li>
 *   <li>A network MJPEG/RTSP stream URL ({@link VideoSourceMode#STREAM_URL}),
 *       such as an ESP32-CAM or smartphone IP camera</li>
 * </ul>
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class FaceRecognitionDevice {

  public enum VideoSourceMode {
    LOCAL_CAMERA,
    BROWSER_BRIDGE,
    STREAM_URL;

    public static VideoSourceMode parse(String raw) {
      if (raw == null || raw.isBlank()) {
        return LOCAL_CAMERA;
      }
      try {
        return VideoSourceMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException ex) {
        return LOCAL_CAMERA;
      }
    }
  }

  private static final Logger LOGGER = Logger.getLogger(FaceRecognitionDevice.class.getName());
  private static final long FRAME_POLL_DELAY_MS = 30L;
  private static final long BRIDGE_WAIT_MS = 250L;
  private static final int CAPTURE_WIDTH = 640;
  private static final int CAPTURE_HEIGHT = 480;
  private static final int CASCADE_MAX_WIDTH = 320;
  private static final AtomicBoolean OPENCV_LOADED = new AtomicBoolean(false);

  private volatile String classifierName;
  private volatile VideoSourceMode videoSourceMode = VideoSourceMode.LOCAL_CAMERA;
  private volatile int cameraIndex = 0;
  private volatile String streamUrl = "";
  private volatile int bridgePort = BrowserCameraBridge.DEFAULT_PORT;
  private volatile Consumer<String> statusConsumer = null;

  private Thread recognition = null;
  private BrowserCameraBridge activeBridge = null;
  private final List<FaceRecognitionDeviceListener> listeners = new CopyOnWriteArrayList<>();
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final boolean openCvAvailable;

  public FaceRecognitionDevice(String classifierName) {
    this.classifierName = classifierName;
    this.openCvAvailable = ensureOpenCvLoaded();
  }

  private static boolean ensureOpenCvLoaded() {
    if (OPENCV_LOADED.get()) {
      return true;
    }
    try {
      OpenCV.loadLocally();
      OPENCV_LOADED.set(true);
      return true;
    } catch (Throwable ex) {
      LOGGER.log(Level.WARNING, "Unable to load native OpenCV library; face recognition disabled", ex);
      return false;
    }
  }

  public void addFaceRecognitionDeviceListener(FaceRecognitionDeviceListener listener) {
    if (listener != null) {
      listeners.add(listener);
    }
  }

  public void removeFaceRecognitionDeviceListener(FaceRecognitionDeviceListener listener) {
    if (listener != null) {
      listeners.remove(listener);
    }
  }

  public void setStatusConsumer(Consumer<String> statusConsumer) {
    this.statusConsumer = statusConsumer;
  }

  public VideoSourceMode getVideoSourceMode() {
    return videoSourceMode;
  }

  public void setVideoSourceMode(VideoSourceMode mode) {
    this.videoSourceMode = mode != null ? mode : VideoSourceMode.LOCAL_CAMERA;
  }

  public int getCameraIndex() {
    return cameraIndex;
  }

  public void setCameraIndex(int cameraIndex) {
    this.cameraIndex = Math.max(0, cameraIndex);
  }

  public String getStreamUrl() {
    return streamUrl;
  }

  public void setStreamUrl(String streamUrl) {
    this.streamUrl = streamUrl != null ? streamUrl.trim() : "";
  }

  public int getBridgePort() {
    return bridgePort;
  }

  public void setBridgePort(int bridgePort) {
    if (bridgePort > 0 && bridgePort <= 65535) {
      this.bridgePort = bridgePort;
    }
  }

  public String getBridgeUrl() {
    BrowserCameraBridge bridge = this.activeBridge;
    if (bridge != null && bridge.isRunning()) {
      return bridge.getUrl();
    }
    return "http://localhost:" + bridgePort;
  }

  private void notifyStatus(String message) {
    LOGGER.info(message);
    Consumer<String> consumer = this.statusConsumer;
    if (consumer != null) {
      consumer.accept(message);
    }
  }

  public synchronized boolean startRecognition() {
    if (!openCvAvailable) {
      notifyStatus("OpenCV native library could not be loaded; video tracking unavailable.");
      return false;
    }
    if (running.get()) {
      return true;
    }
    String modelPath = this.classifierName;
    if (modelPath == null || modelPath.isBlank()) {
      notifyStatus("No OpenCV face detector model configured.");
      return false;
    }

    boolean useYuNet = modelPath.toLowerCase(Locale.ROOT).endsWith(".onnx");
    CascadeClassifier cascadeDetector = null;
    FaceDetectorYN yunetDetector = null;

    if (useYuNet) {
      try {
        yunetDetector = FaceDetectorYN.create(modelPath, "", new Size(320, 320), 0.7f, 0.3f, 5000);
      } catch (Throwable ex) {
        LOGGER.log(Level.WARNING, "Failed to load YuNet ONNX model: " + modelPath, ex);
        notifyStatus("Failed to load YuNet model: " + modelPath);
        return false;
      }
    } else {
      cascadeDetector = new CascadeClassifier();
      if (!cascadeDetector.load(modelPath)) {
        LOGGER.log(Level.WARNING, "Failed to load OpenCV cascade classifier: {0}", modelPath);
        notifyStatus("Failed to load OpenCV cascade classifier: " + modelPath);
        return false;
      }
    }

    VideoSourceMode mode = this.videoSourceMode;
    VideoCapture camera = null;
    BrowserCameraBridge bridge = null;

    if (mode == VideoSourceMode.BROWSER_BRIDGE) {
      bridge = new BrowserCameraBridge(bridgePort);
      try {
        bridge.start();
        this.activeBridge = bridge;
        notifyStatus("Browser camera bridge listening at " + bridge.getUrl()
                + " — open this URL in Chrome to stream your webcam.");
      } catch (IOException ex) {
        LOGGER.log(Level.WARNING, "Unable to start browser camera bridge on port " + bridgePort, ex);
        notifyStatus("Unable to start browser camera bridge on port " + bridgePort + ": " + ex.getMessage());
        bridge.stop();
        return false;
      }
    } else if (mode == VideoSourceMode.STREAM_URL) {
      String url = this.streamUrl;
      if (url.isEmpty()) {
        notifyStatus("Please enter a valid video stream URL (e.g. http://... or rtsp://...).");
        return false;
      }
      camera = new VideoCapture(url);
      if (!camera.isOpened()) {
        notifyStatus("Unable to open video stream URL: " + url);
        camera.release();
        return false;
      }
      camera.set(Videoio.CAP_PROP_BUFFERSIZE, 1);
      notifyStatus("Connected to video stream: " + url);
    } else {
      int idx = this.cameraIndex;
      camera = new VideoCapture(idx);
      if (!camera.isOpened()) {
        notifyStatus("Unable to open USB camera (index " + idx
                + "). On Chromebook, select 'Browser Bridge (Chrome)' or enable USB camera passthrough.");
        camera.release();
        return false;
      }
      camera.set(Videoio.CAP_PROP_FRAME_WIDTH, CAPTURE_WIDTH);
      camera.set(Videoio.CAP_PROP_FRAME_HEIGHT, CAPTURE_HEIGHT);
      camera.set(Videoio.CAP_PROP_BUFFERSIZE, 1);
      notifyStatus("Opened USB camera (index " + idx + ").");
    }

    final CascadeClassifier finalCascade = cascadeDetector;
    final FaceDetectorYN finalYuNet = yunetDetector;
    final VideoCapture finalCamera = camera;
    final BrowserCameraBridge finalBridge = bridge;

    running.set(true);
    recognition = new Thread(() -> {
      Mat frame = new Mat();
      Mat gray = new Mat();
      Mat smallGray = new Mat();
      MatOfRect faceDetections = new MatOfRect();
      Mat yunetFaces = new Mat();
      BufferedImage[] doubleBuffer = new BufferedImage[2];
      int bufferIndex = 0;
      long lastBridgeSeq = 0L;
      long[] seqOut = new long[1];

      try {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
          Mat currentFrame = null;
          Mat decodedBridgeFrame = null;

          if (finalBridge != null) {
            byte[] jpeg = finalBridge.waitForNextFrame(lastBridgeSeq, BRIDGE_WAIT_MS, seqOut);
            if (jpeg == null || jpeg.length == 0) {
              continue;
            }
            lastBridgeSeq = seqOut[0];
            MatOfByte matBuf = new MatOfByte(jpeg);
            try {
              decodedBridgeFrame = Imgcodecs.imdecode(matBuf, Imgcodecs.IMREAD_COLOR);
            } finally {
              matBuf.release();
            }
            if (decodedBridgeFrame != null && !decodedBridgeFrame.empty()) {
              currentFrame = decodedBridgeFrame;
            }
          } else if (finalCamera != null && finalCamera.isOpened() && finalCamera.read(frame) && !frame.empty()) {
            currentFrame = frame;
          }

          try {
            if (currentFrame != null) {
              Rect best = (finalYuNet != null)
                      ? detectWithYuNet(finalYuNet, currentFrame, yunetFaces)
                      : detectWithCascade(finalCascade, currentFrame, gray, smallGray, faceDetections);

              if (best.width > 0 && best.height > 0) {
                Imgproc.rectangle(
                        currentFrame,
                        new Point(best.x, best.y),
                        new Point(best.x + best.width, best.y + best.height),
                        new Scalar(0, 255, 0),
                        2
                );
              }

              doubleBuffer[bufferIndex] = copyMatToBufferedImage(currentFrame, doubleBuffer[bufferIndex]);
              BufferedImage inputImage = doubleBuffer[bufferIndex];
              bufferIndex = 1 - bufferIndex;

              if (inputImage != null && !listeners.isEmpty()) {
                it.gftblues.sixdofarm.Point faceOrigin = new it.gftblues.sixdofarm.Point(best.x, best.y);
                Dimension faceDim = new Dimension(best.width, best.height);
                for (FaceRecognitionDeviceListener listener : listeners) {
                  listener.actionPerformed(faceOrigin, faceDim, inputImage);
                }
              }
            }
          } finally {
            if (decodedBridgeFrame != null) {
              decodedBridgeFrame.release();
            }
          }

          if (finalBridge == null) {
            Thread.sleep(FRAME_POLL_DELAY_MS);
          }
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      } catch (Exception ex) {
        LOGGER.log(Level.WARNING, "Face recognition loop stopped due to error", ex);
      } finally {
        running.set(false);
        faceDetections.release();
        yunetFaces.release();
        smallGray.release();
        gray.release();
        frame.release();
        if (finalCamera != null && finalCamera.isOpened()) {
          finalCamera.release();
        }
        if (finalBridge != null) {
          finalBridge.stop();
        }
      }
    }, "Pierin-oh-FaceRecognition");
    recognition.setDaemon(true);
    recognition.start();
    return true;
  }

  private static Rect detectWithCascade(
          CascadeClassifier detector,
          Mat frame,
          Mat gray,
          Mat smallGray,
          MatOfRect out
  ) {
    if (frame.channels() > 1) {
      Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY);
    } else {
      frame.copyTo(gray);
    }

    double scale = 1.0d;
    Mat detectionInput = gray;
    if (gray.cols() > CASCADE_MAX_WIDTH) {
      scale = (double) CASCADE_MAX_WIDTH / (double) gray.cols();
      int targetH = Math.max(1, (int) Math.round(gray.rows() * scale));
      Imgproc.resize(gray, smallGray, new Size(CASCADE_MAX_WIDTH, targetH), 0, 0, Imgproc.INTER_AREA);
      detectionInput = smallGray;
    }
    Imgproc.equalizeHist(detectionInput, detectionInput);

    detector.detectMultiScale(detectionInput, out);
    Rect best = new Rect();
    for (Rect rect : out.toArray()) {
      if (rect.width > best.width) {
        best = rect;
      }
    }
    if (best.width > 0 && scale < 1.0d) {
      double inv = 1.0d / scale;
      best = new Rect(
              (int) Math.round(best.x * inv),
              (int) Math.round(best.y * inv),
              (int) Math.round(best.width * inv),
              (int) Math.round(best.height * inv)
      );
    }
    return best;
  }

  private static Rect detectWithYuNet(FaceDetectorYN detector, Mat frame, Mat faces) {
    detector.setInputSize(new Size(frame.cols(), frame.rows()));
    detector.detect(frame, faces);
    Rect best = new Rect();
    if (faces.rows() > 0 && faces.cols() >= 4) {
      float[] row = new float[faces.cols()];
      for (int i = 0; i < faces.rows(); i++) {
        faces.get(i, 0, row);
        int w = Math.round(row[2]);
        int h = Math.round(row[3]);
        if (w > best.width) {
          best = new Rect(Math.round(row[0]), Math.round(row[1]), w, h);
        }
      }
    }
    return best;
  }

  public synchronized void stopRecognition() {
    running.set(false);
    if (activeBridge != null) {
      activeBridge.stop();
      activeBridge = null;
    }
    if (recognition != null) {
      recognition.interrupt();
      try {
        recognition.join(1000L);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
      recognition = null;
    }
  }

  public boolean isRunning() {
    return running.get();
  }

  public String getClassifierName() {
    return classifierName;
  }

  public void setClassifierName(String classifierName) {
    this.classifierName = classifierName;
  }

  /**
   * Copies pixel data directly from an OpenCV {@link Mat} into a reusable
   * {@link BufferedImage}'s backing {@link DataBufferByte}, allocating a new
   * image only when dimensions or color type change.
   */
  static BufferedImage copyMatToBufferedImage(Mat m, BufferedImage reusable) {
    if (m == null || m.rows() <= 0 || m.cols() <= 0) {
      return null;
    }
    int type = m.channels() > 1 ? BufferedImage.TYPE_3BYTE_BGR : BufferedImage.TYPE_BYTE_GRAY;
    BufferedImage image = reusable;
    if (image == null
            || image.getWidth() != m.cols()
            || image.getHeight() != m.rows()
            || image.getType() != type) {
      image = new BufferedImage(m.cols(), m.rows(), type);
    }

    WritableRaster wr = image.getRaster();
    if (wr != null) {
      DataBuffer db = wr.getDataBuffer();
      if (db instanceof DataBufferByte) {
        byte[] targetPixels = ((DataBufferByte) db).getData();
        m.get(0, 0, targetPixels);
      } else {
        LOGGER.warning("FaceRecognitionDevice::copyMatToBufferedImage() unexpected DataBuffer type.");
      }
    }
    return image;
  }
}
