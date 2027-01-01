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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import nu.pattern.OpenCV;
import org.opencv.core.Mat;
import org.opencv.core.MatOfRect;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.CascadeClassifier;
import org.opencv.objdetect.FaceDetectorYN;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Class based on OpenCV that uses the PC webcam to track the user's face.
 *
 * <p>Performance optimizations:</p>
 * <ul>
 *   <li>Requests a bounded {@code 640×480} capture resolution and minimal driver buffer</li>
 *   <li>Runs classic {@link CascadeClassifier} on a downscaled grayscale {@link Mat} (max 320 px wide)</li>
 *   <li>Supports modern OpenCV 4.9 YuNet {@code .onnx} models ({@link FaceDetectorYN})</li>
 *   <li>Zero-allocation per-frame {@code Mat -> BufferedImage} conversion via double-buffered
 *       reusable {@link BufferedImage} instances and direct {@code DataBufferByte} copy</li>
 * </ul>
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class FaceRecognitionDevice {

  private static final Logger LOGGER = Logger.getLogger(FaceRecognitionDevice.class.getName());
  private static final long FRAME_POLL_DELAY_MS = 30L;
  private static final int CAPTURE_WIDTH = 640;
  private static final int CAPTURE_HEIGHT = 480;
  private static final int CASCADE_MAX_WIDTH = 320;
  private static final AtomicBoolean OPENCV_LOADED = new AtomicBoolean(false);

  private volatile String classifierName;
  private Thread recognition = null;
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

  public synchronized void startRecognition() {
    if (!openCvAvailable || running.get()) {
      return;
    }
    String modelPath = this.classifierName;
    if (modelPath == null || modelPath.isBlank()) {
      LOGGER.warning("No OpenCV face detector model configured.");
      return;
    }

    boolean useYuNet = modelPath.toLowerCase(Locale.ROOT).endsWith(".onnx");
    CascadeClassifier cascadeDetector = null;
    FaceDetectorYN yunetDetector = null;

    if (useYuNet) {
      try {
        yunetDetector = FaceDetectorYN.create(modelPath, "", new Size(320, 320), 0.7f, 0.3f, 5000);
      } catch (Throwable ex) {
        LOGGER.log(Level.WARNING, "Failed to load YuNet ONNX model: " + modelPath, ex);
        return;
      }
    } else {
      cascadeDetector = new CascadeClassifier();
      if (!cascadeDetector.load(modelPath)) {
        LOGGER.log(Level.WARNING, "Failed to load OpenCV cascade classifier: {0}", modelPath);
        return;
      }
    }

    VideoCapture camera = new VideoCapture(0);
    if (!camera.isOpened()) {
      LOGGER.warning("Unable to open default webcam (index 0).");
      camera.release();
      return;
    }
    camera.set(Videoio.CAP_PROP_FRAME_WIDTH, CAPTURE_WIDTH);
    camera.set(Videoio.CAP_PROP_FRAME_HEIGHT, CAPTURE_HEIGHT);
    camera.set(Videoio.CAP_PROP_BUFFERSIZE, 1);

    final CascadeClassifier finalCascade = cascadeDetector;
    final FaceDetectorYN finalYuNet = yunetDetector;

    running.set(true);
    recognition = new Thread(() -> {
      Mat frame = new Mat();
      Mat gray = new Mat();
      Mat smallGray = new Mat();
      MatOfRect faceDetections = new MatOfRect();
      Mat yunetFaces = new Mat();
      BufferedImage[] doubleBuffer = new BufferedImage[2];
      int bufferIndex = 0;

      try {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
          if (camera.isOpened() && camera.read(frame) && !frame.empty()) {
            Rect best = (finalYuNet != null)
                    ? detectWithYuNet(finalYuNet, frame, yunetFaces)
                    : detectWithCascade(finalCascade, frame, gray, smallGray, faceDetections);

            if (best.width > 0 && best.height > 0) {
              Imgproc.rectangle(
                      frame,
                      new Point(best.x, best.y),
                      new Point(best.x + best.width, best.y + best.height),
                      new Scalar(0, 255, 0),
                      2
              );
            }

            doubleBuffer[bufferIndex] = copyMatToBufferedImage(frame, doubleBuffer[bufferIndex]);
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
          Thread.sleep(FRAME_POLL_DELAY_MS);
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
        if (camera.isOpened()) {
          camera.release();
        }
      }
    }, "Pierin-oh-FaceRecognition");
    recognition.setDaemon(true);
    recognition.start();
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
