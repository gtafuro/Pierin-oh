package it.gftblues.sixdofarm;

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

import it.gftblues.sixdofarm.joints.Shoulder;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * JUnit 5 tests for {@link JointCalibration} and {@link ArmPose}.
 */
public class JointCalibrationTest {

  @Test
  public void testInvertedAndOffsetMapping() {
    JointCalibration cal = new JointCalibration(true, 5, -90, 90);
    assertEquals(-25, cal.toServoAngle(30));
    assertEquals(30, cal.toLogicalAngle(-25));
    // Clamps at bounds
    assertEquals(90, cal.toServoAngle(-90));
    assertEquals(-85, cal.toServoAngle(90));
  }

  @Test
  public void testCalibrationPersistsInConfigurationProperties() {
    SixDOFArmConfiguration cfg = new SixDOFArmConfiguration();
    JointCalibration custom = new JointCalibration(false, -7, -80, 80);
    cfg.setCalibration(Shoulder.ACTION_SV, custom);
    cfg.setLastKnownPose(new ArmPose(10, 20, 30, -15, -25, 65));

    Properties props = cfg.toProperties();
    SixDOFArmConfiguration restored = SixDOFArmConfiguration.fromProperties(props);

    assertEquals(custom, restored.getCalibration(Shoulder.ACTION_SV));
    assertEquals(cfg.getLastKnownPose(), restored.getLastKnownPose());
  }
}
