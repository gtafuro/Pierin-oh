/*
     Servo Motor Control using Arduino and PCA9685 Driver
           by Dejan, https://howtomechatronics.com
           
     Library: https://github.com/NachtRaveVL/PCA9685-Arduino
*/

#include "ROT3U.h"
#include <stdlib.h>
#include <string.h>

#undef DEBUG
#undef DEBUG_ADVANCED

#define SERIAL_BAUD_RATE 115200

#define CMD_TEST_RESPONSE "TR"
#define CMD_SHOULDER_MOVE_HORIZONTALLY "SH"
#define CMD_SHOULDER_MOVE_VERTICALLY "SV"
#define CMD_ELBOW_MOVE_VERTICALLY "EV"
#define CMD_WRIST_ROTATE "WR"
#define CMD_WRIST_MOVE_VERTICALLY "WV"
#define CMD_CLAMP_OPEN "CO"
#define CMD_CLAMP_CLOSE "CC"
#define CMD_CLAMP_SET "CS"
#define CMD_MOVE_ALL "MOVE"
#define CMD_SPEED "SPEED"
#define CMD_STOP "STOP"
#define CMD_RELAX "RELAX"
#define CMD_CALIBRATE "CAL"
#define CMD_SAVE "SAVE"
#define CMD_MOVE_TO_DEFAULT_POSITION "DP"
#define CMD_MOVE_YAKULT "MY"
#define CMD_MOVE_QUEEN "MQ"

#define ACKNOWLEDGE "ACK"

#define ID_OPEN '['
#define ID_CLOSE ']'
#define CHAR_SPACE ' '
#define CHAR_LF '\n'
#define CHAR_CR '\r'
#define CHAR_MINUS '-'
#define CHAR_COMMA ','

#define LINE_BUF_SIZE 80
#define CMD_BUF_SIZE 8
#define ID_BUF_SIZE 24

static char lineBuf[LINE_BUF_SIZE];
static size_t lineLen = 0;
static bool lineOverflow = false;

static char command[CMD_BUF_SIZE];
static char id[ID_BUF_SIZE];
static float deg = 0.0f;
static float moveTargets[NUM_OF_SERVOS];
static bool isMoveAllCmd = false;
static long calParams[3];
static bool isCalCmd = false;

static char pendingAckId[ID_BUF_SIZE];
static bool hasPendingAck = false;

static ROT3U arm;

bool parseCommand(const char* data);
bool dispatchCommand(bool* immediateAck);
void emitAck(const char* ackId);
void waitForMotion();
void moveToDefaultPosition();
void moveYakult();
void moveQueen();

static bool isSpaceChar(char c) {
  return c == ' ' || c == '\t';
}

static bool isUpperAlpha(char c) {
  return c >= 'A' && c <= 'Z';
}

static bool isDigitChar(char c) {
  return c >= '0' && c <= '9';
}

void emitAck(const char* ackId) {
  Serial.print(F(ACKNOWLEDGE));
  Serial.print(CHAR_SPACE);
  Serial.print(ID_OPEN);
  Serial.print(ackId);
  Serial.println(ID_CLOSE);
}

void setup() {
  Serial.begin(SERIAL_BAUD_RATE);
  while (!Serial) {
    ; // wait for serial port to connect. Needed for native USB port only
  }
  Serial.setTimeout(10);
  Serial.println(F("Starting the arm. Please stand away to a safe position."));

  pendingAckId[0] = '\0';
  hasPendingAck = false;
  arm.begin();
}

void loop() {
  // Advance non-blocking multi-servo interpolation
  if (arm.update()) {
    if (hasPendingAck) {
      hasPendingAck = false;
      emitAck(pendingAckId);
    }
  }

  // Always poll serial even while servos are moving (enables instant STOP/RELAX)
  while (Serial.available() > 0) {
    int raw = Serial.read();
    if (raw < 0) {
      break;
    }
    char inChar = (char)raw;

    if (inChar == CHAR_CR) {
      continue;
    }

    if (inChar == CHAR_LF) {
      if (lineOverflow) {
        Serial.println(F("ERR line too long."));
      } else if (lineLen > 0) {
        lineBuf[lineLen] = '\0';
        bool immediateAck = false;
        if (parseCommand(lineBuf) && dispatchCommand(&immediateAck)) {
          if (immediateAck || !arm.isMoving()) {
            hasPendingAck = false;
            emitAck(id);
          } else {
            strncpy(pendingAckId, id, ID_BUF_SIZE - 1);
            pendingAckId[ID_BUF_SIZE - 1] = '\0';
            hasPendingAck = true;
          }
        }
      }
      lineLen = 0;
      lineOverflow = false;
    } else if (lineLen + 1 < LINE_BUF_SIZE) {
      lineBuf[lineLen++] = inChar;
    } else {
      lineOverflow = true;
    }
  }
}

/*
 * SH <deg>              - Shoulder Horizontal [-90..90]
 * SV <deg>              - Shoulder Vertical [-90..90]
 * EV <deg>              - Elbow Vertical [-90..90]
 * WR <deg>              - Wrist Rotate [-90..90]
 * WV <deg>              - Wrist Vertical [-90..90]
 * CO / CC               - Clamp Open / Close
 * CS <deg>              - Clamp Set [20..90]
 * MOVE a,b,c,d,e,f      - Synchronized 6-axis move (SH,SV,EV,WR,WV,CS)
 * SPEED <1..100>        - Adjust interpolation speed
 * STOP                  - Immediate emergency halt
 * RELAX                 - Halt, save pose to EEPROM, and cut PWM torque on all servos
 * CAL <ch>,<min>,<max>  - Calibrate PCA9685 PWM range for channel 0..5 and save to EEPROM
 * SAVE                  - Save current pose & calibration to EEPROM
 * DP                    - Smooth move to default parked position
 * TR                    - Test response (ping)
 * MY / MQ               - Built-in demo routines
 */
bool dispatchCommand(bool* immediateAck) {
  *immediateAck = false;

  if (strcmp(command, CMD_STOP) == 0) {
    arm.stop();
    hasPendingAck = false;
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_RELAX) == 0) {
    arm.relax();
    hasPendingAck = false;
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_SAVE) == 0) {
    arm.saveState();
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_CALIBRATE) == 0 && isCalCmd) {
    if (!arm.setChannelCalibration((int)calParams[0], (uint16_t)calParams[1], (uint16_t)calParams[2])) {
      Serial.println(F("ERR invalid CAL parameters."));
      return false;
    }
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_SPEED) == 0) {
    arm.setSpeed((int)deg);
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_TEST_RESPONSE) == 0) {
    *immediateAck = true;
    return true;
  }

  if (strcmp(command, CMD_MOVE_ALL) == 0 && isMoveAllCmd) {
    arm.moveAll(
      moveTargets[0],
      moveTargets[1],
      moveTargets[2],
      moveTargets[3],
      moveTargets[4],
      moveTargets[5]
    );
    return true;
  }

  if (strcmp(command, CMD_SHOULDER_MOVE_HORIZONTALLY) == 0) {
    arm.moveShoulderHorizontally(deg);
  } else if (strcmp(command, CMD_SHOULDER_MOVE_VERTICALLY) == 0) {
    arm.moveShoulderVertically(deg);
  } else if (strcmp(command, CMD_ELBOW_MOVE_VERTICALLY) == 0) {
    arm.moveElbowVertically(deg);
  } else if (strcmp(command, CMD_WRIST_MOVE_VERTICALLY) == 0) {
    arm.moveWristVertically(deg);
  } else if (strcmp(command, CMD_WRIST_ROTATE) == 0) {
    arm.rotateWrist(deg);
  } else if (strcmp(command, CMD_CLAMP_OPEN) == 0) {
    arm.openClamp();
  } else if (strcmp(command, CMD_CLAMP_CLOSE) == 0) {
    arm.closeClamp();
  } else if (strcmp(command, CMD_CLAMP_SET) == 0) {
    arm.setClamp(deg);
  } else if (strcmp(command, CMD_MOVE_TO_DEFAULT_POSITION) == 0) {
    moveToDefaultPosition();
  } else if (strcmp(command, CMD_MOVE_YAKULT) == 0) {
    moveYakult();
    *immediateAck = true;
  } else if (strcmp(command, CMD_MOVE_QUEEN) == 0) {
    moveQueen();
    *immediateAck = true;
  } else {
    Serial.print(F("ERR unknown command: "));
    Serial.println(command);
    return false;
  }
  return true;
}

static bool parseSignedInt(const char* data, size_t* idx, long* outVal) {
  size_t i = *idx;
  bool negative = false;
  bool hasDigits = false;
  long acc = 0;

  while (data[i] != '\0' && isSpaceChar(data[i])) {
    i++;
  }
  if (data[i] == CHAR_MINUS) {
    negative = true;
    i++;
  }
  while (data[i] != '\0' && isDigitChar(data[i])) {
    hasDigits = true;
    acc = acc * 10 + (data[i] - '0');
    if (acc > 10000) {
      return false;
    }
    i++;
  }
  if (!hasDigits) {
    return false;
  }
  *outVal = negative ? -acc : acc;
  *idx = i;
  return true;
}

static bool parseCommaSeparatedInts(const char* data, size_t* idx, int count, long* outArr) {
  for (int k = 0; k < count; k++) {
    if (!parseSignedInt(data, idx, &outArr[k])) {
      return false;
    }
    if (k < count - 1) {
      while (data[*idx] != '\0' && isSpaceChar(data[*idx])) {
        (*idx)++;
      }
      if (data[*idx] != CHAR_COMMA) {
        return false;
      }
      (*idx)++;
    }
  }
  return true;
}

bool parseCommand(const char* data) {
  size_t i = 0;
  size_t cmdLen = 0;
  size_t idLen = 0;

  command[0] = '\0';
  id[0] = '\0';
  deg = 0.0f;
  isMoveAllCmd = false;
  isCalCmd = false;

  while (data[i] != '\0' && isSpaceChar(data[i])) {
    i++;
  }

  while (data[i] != '\0' && isUpperAlpha(data[i])) {
    if (cmdLen + 1 >= CMD_BUF_SIZE) {
      Serial.println(F("ERR command too long."));
      return false;
    }
    command[cmdLen++] = data[i++];
  }
  command[cmdLen] = '\0';

  if (cmdLen == 0) {
    Serial.println(F("ERR no command found."));
    return false;
  }

  if (strcmp(command, CMD_MOVE_ALL) == 0) {
    long vals[NUM_OF_SERVOS];
    if (!isSpaceChar(data[i]) || !parseCommaSeparatedInts(data, &i, NUM_OF_SERVOS, vals)) {
      Serial.println(F("ERR MOVE requires 6 comma-separated angles."));
      return false;
    }
    for (int k = 0; k < NUM_OF_SERVOS; k++) {
      moveTargets[k] = (float)vals[k];
    }
    isMoveAllCmd = true;
  } else if (strcmp(command, CMD_CALIBRATE) == 0) {
    if (!isSpaceChar(data[i]) || !parseCommaSeparatedInts(data, &i, 3, calParams)) {
      Serial.println(F("ERR CAL requires ch,minPwm,maxPwm."));
      return false;
    }
    isCalCmd = true;
  } else {
    size_t saved = i;
    if (data[i] == CHAR_MINUS || isDigitChar(data[i])) {
      long parsedDeg = 0;
      if (!parseSignedInt(data, &i, &parsedDeg)) {
        Serial.println(F("ERR invalid degrees."));
        return false;
      }
      deg = (float)parsedDeg;
    } else if (isSpaceChar(data[i]) && data[i + 1] != ID_OPEN) {
      long parsedDeg = 0;
      if (parseSignedInt(data, &i, &parsedDeg)) {
        deg = (float)parsedDeg;
      } else {
        i = saved;
      }
    }
  }

  if (!isSpaceChar(data[i]) || data[i + 1] != ID_OPEN) {
    Serial.println(F("ERR space or open bracket missing."));
    return false;
  }
  i += 2;

  while (data[i] != '\0' && isDigitChar(data[i])) {
    if (idLen + 1 >= ID_BUF_SIZE) {
      Serial.println(F("ERR id too long."));
      return false;
    }
    id[idLen++] = data[i++];
  }
  id[idLen] = '\0';

  if (idLen == 0) {
    Serial.println(F("ERR no id found."));
    return false;
  }

  if (data[i] != ID_CLOSE) {
    Serial.println(F("ERR no closing bracket."));
    return false;
  }
  i++;

  while (data[i] != '\0' && isSpaceChar(data[i])) {
    i++;
  }
  if (data[i] != '\0') {
    Serial.println(F("ERR trailing characters."));
    return false;
  }

  return true;
}

void waitForMotion() {
  while (arm.isMoving()) {
    arm.update();
    delay(1);
  }
}

void moveToDefaultPosition() {
  arm.moveAll(0.0f, -60.0f, 60.0f, 0.0f, -60.0f, CLAMP_OPEN);
}

void moveYakult() {
  arm.moveAll(0.0f, 0.0f, 0.0f, -90.0f, 0.0f, CLAMP_OPEN);
  waitForMotion();
  arm.moveAll(0.0f, -90.0f, 0.0f, -90.0f, 45.0f, CLAMP_OPEN);
  waitForMotion();
  arm.setClamp(70.0f);
  waitForMotion();
  arm.moveAll(-45.0f, -90.0f, 0.0f, -90.0f, 0.0f, 70.0f);
  waitForMotion();
  arm.moveWristVertically(45.0f);
  waitForMotion();
  arm.openClamp();
  waitForMotion();
  arm.moveShoulderVertically(0.0f);
  waitForMotion();
}

void moveQueen() {
  arm.moveAll(0.0f, 0.0f, 0.0f, -90.0f, 0.0f, CLAMP_OPEN);
  waitForMotion();
  arm.moveAll(0.0f, -90.0f, 0.0f, -90.0f, 32.0f, CLAMP_OPEN);
  waitForMotion();
  arm.setClamp(90.0f);
  waitForMotion();
  arm.moveAll(-45.0f, -90.0f, 0.0f, -90.0f, 0.0f, 90.0f);
  waitForMotion();
  arm.moveWristVertically(45.0f);
  waitForMotion();
  arm.openClamp();
  waitForMotion();
  arm.moveShoulderVertically(0.0f);
  waitForMotion();
}
