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
import org.opencv.imgproc.Imgproc;
import org.opencv.objdetect.CascadeClassifier;
import org.opencv.videoio.VideoCapture;

/**
 * Class based on OpenCV that uses the PC webcam to track the user's face.
 *
 * @author Gabriele Tafuro
 * @since 1.0
 */
public class FaceRecognitionDevice {

  private static final Logger LOGGER = Logger.getLogger(FaceRecognitionDevice.class.getName());
  private static final long FRAME_POLL_DELAY_MS = 30L;
  private static final AtomicBoolean OPENCV_LOADED = new AtomicBoolean(false);

  private volatile String classifierName;
  private Thread recognition = null;
  private final List<FaceRecognitionDeviceListener> listeners = new CopyOnWriteArrayList<>();
  private final AtomicBoolean running = new AtomicBoolean(false);
  private final boolean openCvAvailable;

  /**
   * Constructor.
   *
   * @param classifierName The OpenCV cascade classifier filename.
   */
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

  /**
   * Starts the face recognition loop on a dedicated daemon thread.
   */
  public synchronized void startRecognition() {
    if (!openCvAvailable || running.get()) {
      return;
    }
    String classifier = this.classifierName;
    if (classifier == null || classifier.isBlank()) {
      LOGGER.warning("No OpenCV classifier file configured.");
      return;
    }

    CascadeClassifier faceDetector = new CascadeClassifier();
    if (!faceDetector.load(classifier)) {
      LOGGER.log(Level.WARNING, "Failed to load OpenCV classifier: {0}", classifier);
      return;
    }

    VideoCapture camera = new VideoCapture(0);
    if (!camera.isOpened()) {
      LOGGER.warning("Unable to open default webcam (index 0).");
      camera.release();
      return;
    }

    running.set(true);
    recognition = new Thread(() -> {
      Mat frame = new Mat();
      MatOfRect faceDetections = new MatOfRect();
      try {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
          if (camera.isOpened() && camera.read(frame) && !frame.empty()) {
            faceDetector.detectMultiScale(frame, faceDetections);
            Rect best = new Rect();
            for (Rect rect : faceDetections.toArray()) {
              if (rect.width > best.width) {
                best = rect;
              }
            }
            if (best.width > 0 && best.height > 0) {
              Imgproc.rectangle(
                      frame,
                      new Point(best.x, best.y),
                      new Point(best.x + best.width, best.y + best.height),
                      new Scalar(0, 255, 0)
              );
            }

            BufferedImage inputImage = mat2BufferedImage(frame);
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
        frame.release();
        if (camera.isOpened()) {
          camera.release();
        }
      }
    }, "Pierin-oh-FaceRecognition");
    recognition.setDaemon(true);
    recognition.start();
  }

  /**
   * Stops the recognition thread cleanly and waits briefly for camera release.
   */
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

  private static BufferedImage mat2BufferedImage(Mat m) {
    if (m == null || m.rows() == 0 || m.cols() == 0) {
      return null;
    }
    int type = m.channels() > 1 ? BufferedImage.TYPE_3BYTE_BGR : BufferedImage.TYPE_BYTE_GRAY;
    int bufferSize = m.channels() * m.cols() * m.rows();
    byte[] b = new byte[bufferSize];
    m.get(0, 0, b);
    BufferedImage image = new BufferedImage(m.cols(), m.rows(), type);
    WritableRaster wr = image.getRaster();
    if (wr != null) {
      DataBuffer db = wr.getDataBuffer();
      if (db instanceof DataBufferByte) {
        final byte[] targetPixels = ((DataBufferByte) db).getData();
        System.arraycopy(b, 0, targetPixels, 0, b.length);
      } else {
        LOGGER.warning("FaceRecognitionDevice::mat2BufferedImage() unexpected DataBuffer type.");
      }
    }
    return image;
  }
}
