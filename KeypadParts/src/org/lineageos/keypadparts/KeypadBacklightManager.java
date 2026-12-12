// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.ContentResolver;
import android.util.Log;

/** Percent-based backlight settings and hardware access shared with system_server. */
public final class KeypadBacklightManager {
    public static final int DEFAULT_PERCENT = 50;

    private static final String TAG = "KeypadBacklight";
    private static final String LEGACY_ENABLED = "t508n_kpled_enabled";
    private static final String LEGACY_BRIGHTNESS = "t508n_kpled_brightness";
    private static final String LEGACY_ENABLED_ALIAS = "keypad_backlight_enabled";
    private static final String LEGACY_BRIGHTNESS_ALIAS = "keypad_backlight_brightness";

    private KeypadBacklightManager() {}

    public static int clampPercent(int percent) {
        return Math.max(0, Math.min(100, percent));
    }

    public static int readPercent(ContentResolver resolver) {
        if (resolver == null) {
            return DEFAULT_PERCENT;
        }
        if (KeypadSettings.getString(resolver, KeypadSettings.BACKLIGHT_LEVEL_PERCENT, null)
                != null) {
            return clampPercent(KeypadSettings.getInt(resolver,
                    KeypadSettings.BACKLIGHT_LEVEL_PERCENT, DEFAULT_PERCENT));
        }

        int percent = DEFAULT_PERCENT;
        if (KeypadSettings.getInt(resolver, LEGACY_ENABLED, 1) == 0
                || KeypadSettings.getInt(resolver, LEGACY_ENABLED_ALIAS, 1) == 0) {
            percent = 0;
        } else {
            String legacyKey = KeypadSettings.getString(resolver, LEGACY_BRIGHTNESS, null) != null
                    ? LEGACY_BRIGHTNESS : LEGACY_BRIGHTNESS_ALIAS;
            int level = KeypadSettings.getInt(resolver, legacyKey, -1);
            if (level >= 0) {
                percent = Math.round(Math.min(127, level) * 100f / 127f);
            }
        }
        // A failed migration must still honor the old disabled state for this read.
        try {
            if (!KeypadSettings.putInt(resolver, KeypadSettings.BACKLIGHT_LEVEL_PERCENT, percent)) {
                Log.w(TAG, "Could not migrate keypad backlight setting");
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not migrate keypad backlight setting", e);
        }
        return percent;
    }

    public static int toHardwareBrightness(int percent) {
        int clamped = clampPercent(percent);
        return clamped == 0 ? 0 : Math.max(1, Math.round(clamped * 127f / 100f));
    }

    public static boolean poke(int percent) {
        int level = toHardwareBrightness(percent);
        return level == 0 ? turnOff() : HardwareControl.setKeypadBacklight(level);
    }

    public static boolean turnOff() {
        return HardwareControl.setKeypadBacklight(0);
    }
}
