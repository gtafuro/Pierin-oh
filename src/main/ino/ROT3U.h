#ifndef ROT3U_h
#define ROT3U_h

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

#define DEFAULT_MOVE_DELAY 10

#undef DEBUG

class ROT3U {
  float lastServoAngles[NUM_OF_SERVOS];

  void move(int channel, float to);

public:
  ROT3U();
  ~ROT3U();

  void begin();

  void moveShoulderVertically(float degrees);
  void moveShoulderHorizontally(float degrees);
  void moveElbowVertically(float degrees);
  void moveWristVertically(float degrees);
  void rotateWrist(float degrees);
  void closeClamp();
  void openClamp();
  void setClamp(float degrees);

  static bool isValid(float degrees);
  static float clampAngle(int channel, float degrees);
};

#endif  // ROT3U_h
