#include "ROT3U.h"
#include <Arduino.h>
#include <Wire.h>
#include "PCA9685.h"

static PCA9685 driver;

// PCA9685 outputs = 12-bit = 4096 steps
// 2.5% of 20ms = 0.5ms ; 12.5% of 20ms = 2.5ms
// 2.5% of 4096 = 102 steps; 12.5% of 4096 = 512 steps
static PCA9685_ServoEvaluator pwmServo(102, 470); // (-90deg, +90deg)

ROT3U::ROT3U() {
  for (int i = 0; i < NUM_OF_SERVOS; i++) {
    lastServoAngles[i] = 0.0f;
  }
  lastServoAngles[SERVO_CLAMP] = CLAMP_MIN;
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
    lastServoAngles[i] = 0.0f;
  }
  lastServoAngles[SERVO_CLAMP] = CLAMP_MIN;
}

void ROT3U::moveShoulderVertically(float degrees) {
  move(SERVO_SHOULDER_Y, degrees);
}

void ROT3U::moveShoulderHorizontally(float degrees) {
  move(SERVO_SHOULDER_X, degrees);
}

void ROT3U::moveElbowVertically(float degrees) {
  move(SERVO_ELBOW, degrees);
}

void ROT3U::moveWristVertically(float degrees) {
  move(SERVO_WRIST_Y, degrees);
}

void ROT3U::rotateWrist(float degrees) {
  move(SERVO_WRIST_X, degrees);
}

void ROT3U::closeClamp() {
  move(SERVO_CLAMP, CLAMP_CLOSE);
}

void ROT3U::openClamp() {
  move(SERVO_CLAMP, CLAMP_OPEN);
}

void ROT3U::setClamp(float degrees) {
  move(SERVO_CLAMP, degrees);
}

void ROT3U::move(int channel, float to) {
  if (channel < 0 || channel >= NUM_OF_SERVOS) {
    return;
  }

  float from = clampAngle(channel, lastServoAngles[channel]);
  float target = clampAngle(channel, to);

#ifdef DEBUG
  Serial.print(F("Channel "));
  Serial.print(channel);
  Serial.print(F(" - from "));
  Serial.print(from);
  Serial.print(F(" - to "));
  Serial.println(target);
#else
  if (target > from) {
    for (float angle = from; angle < target; angle += 1.0f) {
      delay(DEFAULT_MOVE_DELAY);
      driver.setChannelPWM(channel, pwmServo.pwmForAngle(angle));
    }
  } else if (target < from) {
    for (float angle = from; angle > target; angle -= 1.0f) {
      delay(DEFAULT_MOVE_DELAY);
      driver.setChannelPWM(channel, pwmServo.pwmForAngle(angle));
    }
  }
  delay(DEFAULT_MOVE_DELAY);
  driver.setChannelPWM(channel, pwmServo.pwmForAngle(target));
#endif  // DEBUG

  lastServoAngles[channel] = target;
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
