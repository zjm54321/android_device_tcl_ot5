// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.ContentResolver;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.HashMap;
import java.util.Map;

/** Primary-user secure-settings contract shared with the platform-only key handler. */
public final class KeypadSettings {
    public static final String BACKLIGHT_LEVEL_PERCENT = "keypad_backlight_level_pct";
    public static final String BACKLIGHT_TIMEOUT = "t508n_kpled_timeout_ms";
    public static final String HASH_RINGER = "t508n_hash_ringer_cycle";
    public static final String STAR_UNLOCK = "t508n_star_unlock_keyguard";
    public static final String RIGHT_SOFTKEY_SMART_DEL = "t508n_right_softkey_smart_del";
    public static final String KEY_NAVBAR_TEXT_MODE = "t508n_navbar_text_mode";
    public static final String KEY_NAVBAR_DPAD_INDICATOR = "t508n_navbar_dpad_indicator";
    public static final int DEFAULT_TIMEOUT = 10000;
    public static final String[] ACTIONS = {
        "default", "none", "torch", "camera", "home", "back", "recents", "menu",
        "notifications", "screenshot", "volume_up", "volume_down", "media_play_pause",
        "mute_ringer", "dialer"
    };

    /** The 20 front keypad keys and dedicated SOS key; Hangup/Power is not remapped. */
    public static final KeySpec[] PHYSICAL_KEYS = {
        new KeySpec("rear", 148, KeyEvent.KEYCODE_ASSIST, R.string.key_rear, "none", "torch"),
        new KeySpec("menu", 139, KeyEvent.KEYCODE_MENU, R.string.key_menu, "default", "recents"),
        new KeySpec("back", 158, KeyEvent.KEYCODE_BACK, R.string.key_back, "default", "home"),
        new KeySpec("call", 169, KeyEvent.KEYCODE_CALL, R.string.key_call, "default", "none"),
        new KeySpec("up", 103, KeyEvent.KEYCODE_DPAD_UP, R.string.key_up),
        new KeySpec("down", 108, KeyEvent.KEYCODE_DPAD_DOWN, R.string.key_down),
        new KeySpec("left", 105, KeyEvent.KEYCODE_DPAD_LEFT, R.string.key_left),
        new KeySpec("right", 106, KeyEvent.KEYCODE_DPAD_RIGHT, R.string.key_right),
        new KeySpec("center", 28, KeyEvent.KEYCODE_DPAD_CENTER, R.string.key_center),
        new KeySpec("1", 2, KeyEvent.KEYCODE_1, R.string.key_1),
        new KeySpec("2", 3, KeyEvent.KEYCODE_2, R.string.key_2),
        new KeySpec("3", 4, KeyEvent.KEYCODE_3, R.string.key_3),
        new KeySpec("4", 5, KeyEvent.KEYCODE_4, R.string.key_4),
        new KeySpec("5", 6, KeyEvent.KEYCODE_5, R.string.key_5),
        new KeySpec("6", 7, KeyEvent.KEYCODE_6, R.string.key_6),
        new KeySpec("7", 8, KeyEvent.KEYCODE_7, R.string.key_7),
        new KeySpec("8", 9, KeyEvent.KEYCODE_8, R.string.key_8),
        new KeySpec("9", 10, KeyEvent.KEYCODE_9, R.string.key_9),
        new KeySpec("0", 11, KeyEvent.KEYCODE_0, R.string.key_0),
        new KeySpec("star", 522, KeyEvent.KEYCODE_STAR, R.string.key_star),
        new KeySpec("pound", 523, KeyEvent.KEYCODE_POUND, R.string.key_pound),
    };

    private KeypadSettings() {}

    public static final class KeySpec {
        public final String id;
        public final int scanCode;
        public final int keyCode;
        public final int title;
        public final String defaultShort;
        public final String defaultLong;

        KeySpec(String id, int scanCode, int keyCode, int title) {
            this(id, scanCode, keyCode, title, "default", "default");
        }

        KeySpec(String id, int scanCode, int keyCode, int title,
                String defaultShort, String defaultLong) {
            this.id = id;
            this.scanCode = scanCode;
            this.keyCode = keyCode;
            this.title = title;
            this.defaultShort = defaultShort;
            this.defaultLong = defaultLong;
        }

        public String actionKey(boolean longPress) {
            return "t508n_key_" + id + (longPress ? "_long_action" : "_short_action");
        }

        public int digit() {
            return keyCode >= KeyEvent.KEYCODE_1 && keyCode <= KeyEvent.KEYCODE_9
                    ? keyCode - KeyEvent.KEYCODE_1 + 1 : 0;
        }
    }

    public static KeySpec findKey(String id) {
        for (KeySpec key : PHYSICAL_KEYS) {
            if (key.id.equals(id)) {
                return key;
            }
        }
        return null;
    }

    public static KeySpec forEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_POWER
                || event.getKeyCode() == KeyEvent.KEYCODE_ENDCALL || event.getScanCode() == 116) {
            return null;
        }
        for (KeySpec key : PHYSICAL_KEYS) {
            if (key.scanCode == event.getScanCode()) {
                return key;
            }
        }
        for (KeySpec key : PHYSICAL_KEYS) {
            if (key.keyCode == event.getKeyCode()) {
                return key;
            }
        }
        return null;
    }

    public static String speedDialKey(int digit) {
        return "t508n_speed_dial_" + digit;
    }

    public static String[] allKeys() {
        String[] keys = new String[5 + PHYSICAL_KEYS.length * 2 + 9];
        keys[0] = BACKLIGHT_LEVEL_PERCENT;
        keys[1] = BACKLIGHT_TIMEOUT;
        keys[2] = HASH_RINGER;
        keys[3] = STAR_UNLOCK;
        keys[4] = RIGHT_SOFTKEY_SMART_DEL;
        int index = 5;
        for (KeySpec key : PHYSICAL_KEYS) {
            keys[index++] = key.actionKey(false);
            keys[index++] = key.actionKey(true);
        }
        for (int digit = 1; digit <= 9; digit++) {
            keys[index++] = speedDialKey(digit);
        }
        return keys;
    }

    public static int getInt(ContentResolver resolver, String key, int defaultValue) {
        return Settings.Secure.getIntForUser(resolver, key, defaultValue, UserHandle.USER_SYSTEM);
    }

    public static String getString(ContentResolver resolver, String key, String defaultValue) {
        String value = Settings.Secure.getStringForUser(resolver, key, UserHandle.USER_SYSTEM);
        return value == null ? defaultValue : value;
    }

    public static boolean putInt(ContentResolver resolver, String key, int value) {
        return Settings.Secure.putIntForUser(resolver, key, value, UserHandle.USER_SYSTEM);
    }

    public static boolean putString(ContentResolver resolver, String key, String value) {
        return Settings.Secure.putStringForUser(resolver, key, value, UserHandle.USER_SYSTEM);
    }

    public static String validAction(String value, String defaultValue) {
        for (String action : ACTIONS) {
            if (action.equals(value)) {
                return action;
            }
        }
        return defaultValue;
    }

    public static int validTimeout(int value) {
        return value == -1 || value == 0 || value == 5000 || value == 10000
                || value == 30000 || value == 60000 ? value : DEFAULT_TIMEOUT;
    }

    /** Immutable snapshot: input handling never reads the settings provider. */
    public static final class Config {
        public final int backlightPercent;
        public final int timeoutMs;
        public final boolean hashRinger;
        public final boolean starUnlock;
        public final boolean rightSoftkeySmartDel;
        private final Map<String, String> mShortActions = new HashMap<>();
        private final Map<String, String> mLongActions = new HashMap<>();
        private final String[] mNumbers = new String[9];

        public Config() {
            this(null);
        }

        public Config(ContentResolver resolver) {
            backlightPercent = KeypadBacklightManager.readPercent(resolver);
            timeoutMs = resolver == null ? DEFAULT_TIMEOUT
                    : validTimeout(getInt(resolver, BACKLIGHT_TIMEOUT, DEFAULT_TIMEOUT));
            hashRinger = resolver == null || getInt(resolver, HASH_RINGER, 1) != 0;
            starUnlock = resolver == null || getInt(resolver, STAR_UNLOCK, 1) != 0;
            rightSoftkeySmartDel = resolver == null
                    || getInt(resolver, RIGHT_SOFTKEY_SMART_DEL, 1) != 0;
            for (KeySpec key : PHYSICAL_KEYS) {
                mShortActions.put(key.id, resolver == null ? key.defaultShort : validAction(
                        getString(resolver, key.actionKey(false), key.defaultShort),
                        key.defaultShort));
                mLongActions.put(key.id, resolver == null ? key.defaultLong : validAction(
                        getString(resolver, key.actionKey(true), key.defaultLong),
                        key.defaultLong));
            }
            for (int digit = 1; digit <= 9; digit++) {
                mNumbers[digit - 1] = resolver == null ? ""
                        : getString(resolver, speedDialKey(digit), "").trim();
            }
        }

        public String action(KeySpec key, boolean longPress) {
            return (longPress ? mLongActions : mShortActions).get(key.id);
        }

        public String number(int digit) {
            return mNumbers[digit - 1];
        }
    }
}
