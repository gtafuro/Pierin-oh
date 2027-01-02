#include "ROT3U.h"
#include <Arduino.h>
#include <EEPROM.h>
#include <Wire.h>
#include <math.h>
#include <stddef.h>
#include <string.h>
#include "PCA9685.h"

static PCA9685 driver;

static const float PI_F = 3.14159265f;
static const uint32_t EEPROM_MAGIC = 0x5049484FUL; // "PIHO"
static const uint32_t EEPROM_VERSION = 1;
static const int EEPROM_ADDR = 0;

struct ArmEepromData {
  uint32_t magic;
  uint32_t version;
  float angles[NUM_OF_SERVOS];
  uint16_t minPwm[NUM_OF_SERVOS];
  uint16_t maxPwm[NUM_OF_SERVOS];
  uint16_t checksum;
};

static uint16_t computeChecksum(const ArmEepromData& data) {
  const uint8_t* bytes = reinterpret_cast<const uint8_t*>(&data);
  size_t len = offsetof(ArmEepromData, checksum);
  uint16_t sum = 0xA55A;
  for (size_t i = 0; i < len; i++) {
    sum = (uint16_t)((sum << 5) ^ (sum >> 11) ^ bytes[i]);
  }
  return sum;
}

ROT3U::ROT3U()
  : moveStartMs(0),
    moveDurationMs(0),
    lastUpdateMs(0),
    stepDelayMs(DEFAULT_MOVE_DELAY),
    moving(false),
    relaxed(true) {
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    currentAngles[i] = 0.0f;
    startAngles[i] = 0.0f;
    targetAngles[i] = 0.0f;
    minPwm[i] = DEFAULT_MIN_PWM;
    maxPwm[i] = DEFAULT_MAX_PWM;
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

  if (!loadState()) {
    for (int i = 0; i < NUM_OF_SERVOS; i++) {
      currentAngles[i] = 0.0f;
      minPwm[i] = DEFAULT_MIN_PWM;
      maxPwm[i] = DEFAULT_MAX_PWM;
    }
    currentAngles[SERVO_CLAMP] = CLAMP_MIN;
  }
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    startAngles[i] = currentAngles[i];
    targetAngles[i] = currentAngles[i];
  }
  moving = false;
  relaxed = true;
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
  relaxed = false;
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
  relaxed = false;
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

void ROT3U::relax() {
  stop();
  saveState();
#ifndef DEBUG
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    driver.setChannelOff(i);
  }
#endif
  relaxed = true;
}

bool ROT3U::setChannelCalibration(int channel, uint16_t minPulse, uint16_t maxPulse) {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return false;
  }
  if (minPulse < MIN_SAFE_PWM || maxPulse > MAX_SAFE_PWM || minPulse >= maxPulse) {
    return false;
  }
  minPwm[channel] = minPulse;
  maxPwm[channel] = maxPulse;
  saveState();
  return true;
}

uint16_t ROT3U::getChannelMinPwm(int channel) const {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return DEFAULT_MIN_PWM;
  }
  return minPwm[channel];
}

uint16_t ROT3U::getChannelMaxPwm(int channel) const {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return DEFAULT_MAX_PWM;
  }
  return maxPwm[channel];
}

void ROT3U::saveState() {
  ArmEepromData data;
  memset(&data, 0, sizeof(data));
  data.magic = EEPROM_MAGIC;
  data.version = EEPROM_VERSION;
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    data.angles[i] = clampAngle(i, currentAngles[i]);
    data.minPwm[i] = minPwm[i];
    data.maxPwm[i] = maxPwm[i];
  }
  data.checksum = computeChecksum(data);
  EEPROM.put(EEPROM_ADDR, data);
}

bool ROT3U::loadState() {
  ArmEepromData data;
  EEPROM.get(EEPROM_ADDR, data);
  if (data.magic != EEPROM_MAGIC || data.version != EEPROM_VERSION) {
    return false;
  }
  if (data.checksum != computeChecksum(data)) {
    return false;
  }
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    currentAngles[i] = clampAngle(i, data.angles[i]);
    if (data.minPwm[i] >= MIN_SAFE_PWM && data.maxPwm[i] <= MAX_SAFE_PWM && data.minPwm[i] < data.maxPwm[i]) {
      minPwm[i] = data.minPwm[i];
      maxPwm[i] = data.maxPwm[i];
    } else {
      minPwm[i] = DEFAULT_MIN_PWM;
      maxPwm[i] = DEFAULT_MAX_PWM;
    }
  }
  return true;
}

bool ROT3U::isMoving() const {
  return moving;
}

bool ROT3U::isRelaxed() const {
  return relaxed;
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

uint16_t ROT3U::angleToPwm(int channel, float angle) const {
  float clamped = clampAngle(channel, angle);
  float ratio = (clamped - SERVO_MIN_ANGLE) / (SERVO_MAX_ANGLE - SERVO_MIN_ANGLE);
  float pwm = (float)minPwm[channel] + ratio * (float)(maxPwm[channel] - minPwm[channel]);
  return (uint16_t)lroundf(pwm);
}

void ROT3U::applyPwm(int channel, float angle) {
#ifdef DEBUG
  Serial.print(F("Ch "));
  Serial.print(channel);
  Serial.print(F(" -> "));
  Serial.println(angle);
#else
  driver.setChannelPWM(channel, angleToPwm(channel, angle));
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
