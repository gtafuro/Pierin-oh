#ifndef ROT3U_h
#define ROT3U_h

#include <stdint.h>

#define NUM_OF_SERVOS 6

#define SERVO_SHOULDER_X 0
#define SERVO_SHOULDER_Y 1
#define SERVO_ELBOW 2
#define SERVO_WRIST_Y 3
#define SERVO_WRIST_X 4
#define SERVO_CLAMP 5

#define SERVO_MIN_ANGLE -90.0f
#define SERVO_MAX_ANGLE 90.0f

#define CLAMP_MIN 20.0f
#define CLAMP_CLOSE 90.0f
#define CLAMP_OPEN CLAMP_MIN

#define DEFAULT_MIN_PWM 102
#define DEFAULT_MAX_PWM 470
#define MIN_SAFE_PWM 50
#define MAX_SAFE_PWM 650

#define DEFAULT_MOVE_DELAY 10
#define MIN_STEP_DELAY_MS 5
#define MAX_STEP_DELAY_MS 25
#define UPDATE_INTERVAL_MS 10

#undef DEBUG

class ROT3U {
  float currentAngles[NUM_OF_SERVOS];
  float startAngles[NUM_OF_SERVOS];
  float targetAngles[NUM_OF_SERVOS];
  uint16_t minPwm[NUM_OF_SERVOS];
  uint16_t maxPwm[NUM_OF_SERVOS];

  unsigned long moveStartMs;
  unsigned long moveDurationMs;
  unsigned long lastUpdateMs;
  unsigned int stepDelayMs;
  bool moving;
  bool relaxed;

  void startSingleMove(int channel, float degrees);
  void applyPwm(int channel, float angle);
  uint16_t angleToPwm(int channel, float angle) const;

public:
  ROT3U();
  ~ROT3U();

  void begin();

  // Single-joint non-blocking moves
  void moveShoulderVertically(float degrees);
  void moveShoulderHorizontally(float degrees);
  void moveElbowVertically(float degrees);
  void moveWristVertically(float degrees);
  void rotateWrist(float degrees);
  void closeClamp();
  void openClamp();
  void setClamp(float degrees);

  // Coordinated 6-joint non-blocking move (synchronized cosine ease-in-out)
  void moveAll(float sh, float sv, float ev, float wr, float wv, float cs);

  // Non-blocking motion ticker: call in loop(). Returns true when a motion just completed.
  bool update();

  // Immediately halts any active motion at current angles
  void stop();

  // Halts motion, saves pose to EEPROM, and disables PWM holding torque on all servos
  void relax();

  // Per-channel PWM calibration persisted in EEPROM
  bool setChannelCalibration(int channel, uint16_t minPulse, uint16_t maxPulse);
  uint16_t getChannelMinPwm(int channel) const;
  uint16_t getChannelMaxPwm(int channel) const;

  // EEPROM state persistence (last pose + per-channel PWM calibration)
  void saveState();
  bool loadState();

  bool isMoving() const;
  bool isRelaxed() const;
  void setSpeed(int speedPercent);
  unsigned int getStepDelayMs() const;
  float getCurrentAngle(int channel) const;

  static bool isValid(float degrees);
  static float clampAngle(int channel, float degrees);
};

#endif  // ROT3U_h
