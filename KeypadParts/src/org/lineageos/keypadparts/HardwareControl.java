// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.util.Log;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Platform-only keypad backlight access, shared with system_server. */
public final class HardwareControl {
    public static final String BACKLIGHT_PATH = "/sys/class/leds/keyboard-backlight/brightness";

    private HardwareControl() {}

    public static boolean setKeypadBacklight(int level) {
        try (FileOutputStream stream = new FileOutputStream(BACKLIGHT_PATH)) {
            int clamped = Math.max(0, Math.min(127, level));
            stream.write((Integer.toString(clamped) + "\n").getBytes(StandardCharsets.US_ASCII));
            return true;
        } catch (IOException | SecurityException e) {
            Log.w("KeypadHardware", "Could not write keypad backlight", e);
            return false;
        }
    }

    public static int getKeypadBacklight() {
        try (BufferedReader reader = new BufferedReader(new FileReader(BACKLIGHT_PATH))) {
            String line = reader.readLine();
            return line == null ? 0 : Math.max(0, Math.min(127, Integer.parseInt(line.trim())));
        } catch (IOException | SecurityException | NumberFormatException e) {
            return 0;
        }
    }
}
