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

#define CMD_TEST_RESPONSE "TR"
#define CMD_SHOULDER_MOVE_HORIZONTALLY "SH"
#define CMD_SHOULDER_MOVE_VERTICALLY "SV"
#define CMD_ELBOW_MOVE_VERTICALLY "EV"
#define CMD_WRIST_ROTATE "WR"
#define CMD_WRIST_MOVE_VERTICALLY "WV"
#define CMD_CLAMP_OPEN "CO"
#define CMD_CLAMP_CLOSE "CC"
#define CMD_CLAMP_SET "CS"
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

#define LINE_BUF_SIZE 64
#define CMD_BUF_SIZE 8
#define ID_BUF_SIZE 24

static char lineBuf[LINE_BUF_SIZE];
static size_t lineLen = 0;
static bool lineOverflow = false;

static char command[CMD_BUF_SIZE];
static char id[ID_BUF_SIZE];
static float deg = 0.0f;

static ROT3U arm;

bool parseCommand(const char* data);
bool dispatchCommand();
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

void setup() {
  Serial.begin(9600);
  while (!Serial) {
    ; // wait for serial port to connect. Needed for native USB port only
  }
  Serial.setTimeout(10);
  Serial.println(F("Starting the arm. Please stand away to a safe position."));

  arm.begin();
}

void loop() {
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
        if (parseCommand(lineBuf) && dispatchCommand()) {
#ifdef DEBUG_ADVANCED
          Serial.print(F("Loop Command: "));
          Serial.println(command);
          Serial.print(F("Loop Degrees: "));
          Serial.println(deg);
          Serial.print(F("Loop id: "));
          Serial.println(id);
#endif
          Serial.print(F(ACKNOWLEDGE));
          Serial.print(CHAR_SPACE);
          Serial.print(ID_OPEN);
          Serial.print(id);
          Serial.println(ID_CLOSE);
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
 * SH - Shoulder Horizontal > 0 LHS, < 0 RHS
 * SV - Shoulder Vertical > 0 backward, < 0 forward
 * EV - Elbow Vertical < 0 backward, > 0 forward
 * WR - Wrist Rotate < 0 counterclockwise, > 0 clockwise
 * WV - Wrist Vertical < 0 backward, > 0 forward
 * CO - Clamp Open
 * CC - Clamp Closed
 * CS - Clamp Set [20..90]
 * DP - Default Position
 * MY - Move Yakult
 * MQ - Move Queen
 * TR - Test Response (ping)
 */
bool dispatchCommand() {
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
  } else if (strcmp(command, CMD_MOVE_YAKULT) == 0) {
    moveYakult();
  } else if (strcmp(command, CMD_MOVE_QUEEN) == 0) {
    moveQueen();
  } else if (strcmp(command, CMD_MOVE_TO_DEFAULT_POSITION) == 0) {
    moveToDefaultPosition();
  } else if (strcmp(command, CMD_TEST_RESPONSE) == 0) {
    // Ping command: acknowledge without moving servos
  } else {
    Serial.print(F("ERR unknown command: "));
    Serial.println(command);
    return false;
  }
  return true;
}

/**
 * Parses a command matching:
 *   ^[ \t]*[A-Z]+-?[0-9]*[ \t]\[[0-9]+\][ \t]*$
 *
 * Examples:
 *   SV-20 [123456]
 *   WR50 [12345]
 *   CO [1234567]
 */
bool parseCommand(const char* data) {
  size_t i = 0;
  size_t cmdLen = 0;
  size_t idLen = 0;
  bool negative = false;
  bool hasDigits = false;
  long parsedDeg = 0;

  command[0] = '\0';
  id[0] = '\0';
  deg = 0.0f;

  // Skip leading whitespace
  while (data[i] != '\0' && isSpaceChar(data[i])) {
    i++;
  }

  // Read uppercase action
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

  // Optional minus sign
  if (data[i] == CHAR_MINUS) {
    negative = true;
    i++;
  }

  // Optional degree digits
  while (data[i] != '\0' && isDigitChar(data[i])) {
    hasDigits = true;
    parsedDeg = parsedDeg * 10 + (data[i] - '0');
    if (parsedDeg > 1000) {
      Serial.println(F("ERR invalid degrees."));
      return false;
    }
    i++;
  }

  if (negative && !hasDigits) {
    Serial.println(F("ERR invalid degrees."));
    return false;
  }
  deg = negative ? -(float)parsedDeg : (float)parsedDeg;

  // Expect space + '['
  if (!isSpaceChar(data[i]) || data[i + 1] != ID_OPEN) {
    Serial.println(F("ERR space or open bracket missing."));
    return false;
  }
  i += 2;

  // Read numeric command ID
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

  // Allow trailing spaces only
  while (data[i] != '\0' && isSpaceChar(data[i])) {
    i++;
  }
  if (data[i] != '\0') {
    Serial.println(F("ERR trailing characters."));
    return false;
  }

  return true;
}

void moveToDefaultPosition() {
  arm.moveShoulderHorizontally(0.0f);
  delay(500);
  arm.moveShoulderVertically(0.0f);
  delay(500);
  arm.moveElbowVertically(0.0f);
  delay(500);
  arm.rotateWrist(-90.0f);
  delay(500);
  arm.moveWristVertically(0.0f);
  delay(500);
  arm.setClamp(CLAMP_OPEN);
  delay(500);
  arm.moveWristVertically(-90.0f);
  delay(500);
  arm.moveElbowVertically(-90.0f);
  delay(500);
  arm.moveShoulderVertically(-90.0f);
  delay(500);
  arm.moveElbowVertically(85.0f);
}

void moveYakult() {
  arm.openClamp();
  arm.rotateWrist(-90.0f);
  arm.moveShoulderVertically(0.0f);
  delay(500);
  arm.moveShoulderHorizontally(0.0f);
  delay(500);
  arm.moveShoulderVertically(-90.0f);
  delay(500);
  arm.moveElbowVertically(0.0f);
  delay(500);
  arm.moveWristVertically(45.0f);
  delay(500);
  arm.setClamp(70.0f);
  delay(500);
  arm.moveWristVertically(0.0f);
  delay(500);
  arm.moveShoulderHorizontally(-45.0f);
  delay(500);
  arm.moveWristVertically(45.0f);
  delay(500);
  arm.openClamp();
  arm.moveShoulderVertically(0.0f);
}

void moveQueen() {
  arm.openClamp();
  arm.rotateWrist(-90.0f);
  arm.moveShoulderVertically(0.0f);
  delay(500);
  arm.moveShoulderHorizontally(0.0f);
  delay(500);
  arm.moveShoulderVertically(-90.0f);
  delay(500);
  arm.moveElbowVertically(0.0f);
  delay(500);
  arm.moveWristVertically(32.0f);
  delay(500);
  arm.setClamp(90.0f);
  delay(500);
  arm.moveWristVertically(0.0f);
  delay(500);
  arm.moveShoulderHorizontally(-45.0f);
  delay(500);
  arm.moveWristVertically(45.0f);
  delay(500);
  arm.openClamp();
  arm.moveShoulderVertically(0.0f);
}
