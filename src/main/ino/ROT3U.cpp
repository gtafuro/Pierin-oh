#include "ROT3U.h"
#include <Arduino.h>
#include <Wire.h>
#include <math.h>
#include "PCA9685.h"

static PCA9685 driver;

// PCA9685 outputs = 12-bit = 4096 steps
// 2.5% of 20ms = 0.5ms ; 12.5% of 20ms = 2.5ms
// 2.5% of 4096 = 102 steps; 12.5% of 4096 = 512 steps
static PCA9685_ServoEvaluator pwmServo(102, 470); // (-90deg, +90deg)

static const float PI_F = 3.14159265f;

ROT3U::ROT3U()
  : moveStartMs(0),
    moveDurationMs(0),
    lastUpdateMs(0),
    stepDelayMs(DEFAULT_MOVE_DELAY),
    moving(false) {
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    currentAngles[i] = 0.0f;
    startAngles[i] = 0.0f;
    targetAngles[i] = 0.0f;
  }
  currentAngles[SERVO_CLAMP] = CLAMP_MIN;
  startAngles[SERVO_CLAMP] = CLAMP_MIN;
  targetAngles[SERVO_CLAMP] = CLAMP_MIN;
}

ROT3U::~ROT3U() {
}

void ROT3U::begin() {
  Wire.begin();                 // Wire must be started first
  Wire.setClock(400000);        // Supported baud rates are 100kHz, 400kHz, and 1000kHz
  driver.resetDevices();        // Software resets all PCA9685 devices on Wire line

  driver.init(B000000);         // Address pins A5-A0 set to B000000
  driver.setPWMFrequency(50);   // Set frequency to 50Hz

  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    currentAngles[i] = 0.0f;
    startAngles[i] = 0.0f;
    targetAngles[i] = 0.0f;
  }
  currentAngles[SERVO_CLAMP] = CLAMP_MIN;
  startAngles[SERVO_CLAMP] = CLAMP_MIN;
  targetAngles[SERVO_CLAMP] = CLAMP_MIN;
  moving = false;
}

void ROT3U::moveShoulderVertically(float degrees) {
  startSingleMove(SERVO_SHOULDER_Y, degrees);
}

void ROT3U::moveShoulderHorizontally(float degrees) {
  startSingleMove(SERVO_SHOULDER_X, degrees);
}

void ROT3U::moveElbowVertically(float degrees) {
  startSingleMove(SERVO_ELBOW, degrees);
}

void ROT3U::moveWristVertically(float degrees) {
  startSingleMove(SERVO_WRIST_Y, degrees);
}

void ROT3U::rotateWrist(float degrees) {
  startSingleMove(SERVO_WRIST_X, degrees);
}

void ROT3U::closeClamp() {
  startSingleMove(SERVO_CLAMP, CLAMP_CLOSE);
}

void ROT3U::openClamp() {
  startSingleMove(SERVO_CLAMP, CLAMP_OPEN);
}

void ROT3U::setClamp(float degrees) {
  startSingleMove(SERVO_CLAMP, degrees);
}

void ROT3U::startSingleMove(int channel, float degrees) {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return;
  }
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    startAngles[i] = currentAngles[i];
    targetAngles[i] = currentAngles[i];
  }
  targetAngles[channel] = clampAngle(channel, degrees);

  float delta = fabsf(targetAngles[channel] - startAngles[channel]);
  moveStartMs = millis();
  lastUpdateMs = moveStartMs;
  moveDurationMs = (unsigned long)(delta * (float)stepDelayMs);
  if (moveDurationMs == 0) {
    currentAngles[channel] = targetAngles[channel];
    applyPwm(channel, currentAngles[channel]);
    moving = false;
  } else {
    moving = true;
  }
}

void ROT3U::moveAll(float sh, float sv, float ev, float wr, float wv, float cs) {
  float requested[NUM_OF_SERVOS];
  requested[SERVO_SHOULDER_X] = clampAngle(SERVO_SHOULDER_X, sh);
  requested[SERVO_SHOULDER_Y] = clampAngle(SERVO_SHOULDER_Y, sv);
  requested[SERVO_ELBOW]      = clampAngle(SERVO_ELBOW, ev);
  requested[SERVO_WRIST_Y]    = clampAngle(SERVO_WRIST_Y, wv);
  requested[SERVO_WRIST_X]    = clampAngle(SERVO_WRIST_X, wr);
  requested[SERVO_CLAMP]      = clampAngle(SERVO_CLAMP, cs);

  float maxDelta = 0.0f;
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    startAngles[i] = currentAngles[i];
    targetAngles[i] = requested[i];
    float d = fabsf(targetAngles[i] - startAngles[i]);
    if (d > maxDelta) {
      maxDelta = d;
    }
  }

  moveStartMs = millis();
  lastUpdateMs = moveStartMs;
  moveDurationMs = (unsigned long)(maxDelta * (float)stepDelayMs);
  if (moveDurationMs == 0) {
    for (int i = 0; i < NUM_OF_SERVOS; i++) {
      currentAngles[i] = targetAngles[i];
      applyPwm(i, currentAngles[i]);
    }
    moving = false;
  } else {
    moving = true;
  }
}

bool ROT3U::update() {
  if (!moving) {
    return false;
  }

  unsigned long now = millis();
  if (now - lastUpdateMs < UPDATE_INTERVAL_MS && (now - moveStartMs) < moveDurationMs) {
    return false;
  }
  lastUpdateMs = now;

  unsigned long elapsed = now - moveStartMs;
  float progress = (moveDurationMs == 0 || elapsed >= moveDurationMs)
          ? 1.0f
          : ((float)elapsed / (float)moveDurationMs);

  // Cosine ease-in-out profile for smooth acceleration/deceleration
  float eased = 0.5f * (1.0f - cosf(PI_F * progress));

  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    if (fabsf(targetAngles[i] - startAngles[i]) > 0.01f) {
      float nextAngle = (progress >= 1.0f)
              ? targetAngles[i]
              : (startAngles[i] + (targetAngles[i] - startAngles[i]) * eased);
      currentAngles[i] = clampAngle(i, nextAngle);
      applyPwm(i, currentAngles[i]);
    }
  }

  if (progress >= 1.0f) {
    moving = false;
    return true;
  }
  return false;
}

void ROT3U::stop() {
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    startAngles[i] = currentAngles[i];
    targetAngles[i] = currentAngles[i];
  }
  moving = false;
}

bool ROT3U::isMoving() const {
  return moving;
}

void ROT3U::setSpeed(int speedPercent) {
  if (speedPercent < 1) {
    speedPercent = 1;
  } else if (speedPercent > 100) {
    speedPercent = 100;
  }
  stepDelayMs = (unsigned int)(MAX_STEP_DELAY_MS - ((speedPercent - 1) * (MAX_STEP_DELAY_MS - MIN_STEP_DELAY_MS)) / 99);
}

unsigned int ROT3U::getStepDelayMs() const {
  return stepDelayMs;
}

float ROT3U::getCurrentAngle(int channel) const {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return 0.0f;
  }
  return currentAngles[channel];
}

void ROT3U::applyPwm(int channel, float angle) {
#ifdef DEBUG
  Serial.print(F("Ch "));
  Serial.print(channel);
  Serial.print(F(" -> "));
  Serial.println(angle);
#else
  driver.setChannelPWM(channel, pwmServo.pwmForAngle(angle));
#endif
}

bool ROT3U::isValid(float degrees) {
  return degrees >= SERVO_MIN_ANGLE && degrees <= SERVO_MAX_ANGLE;
}

float ROT3U::clampAngle(int channel, float degrees) {
  float minAngle = (channel == SERVO_CLAMP) ? CLAMP_MIN : SERVO_MIN_ANGLE;
  float maxAngle = (channel == SERVO_CLAMP) ? CLAMP_CLOSE : SERVO_MAX_ANGLE;
  if (degrees < minAngle) {
    return minAngle;
  }
  if (degrees > maxAngle) {
    return maxAngle;
  }
  return degrees;
}
