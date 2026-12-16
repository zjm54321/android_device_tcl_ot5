// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.app.KeyguardManager;
import android.app.StatusBarManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.VibrationEffect;
import android.os.VibratorManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.widget.Toast;

import com.android.internal.os.DeviceKeyHandler;
import com.android.internal.util.ScreenshotHelper;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Platform-only handler loaded by PhoneWindowManager from KeypadParts.apk. */
public final class T508NKeyHandler implements DeviceKeyHandler {
    private static final String TAG = "T508NKeyHandler";
    private final Context mContext;
    private final Handler mHandler;
    private final Handler mUiHandler = new Handler(Looper.getMainLooper());
    private final Object mLock = new Object();
    private final Map<String, Press> mPresses = new HashMap<>();
    private volatile KeypadSettings.Config mConfig = new KeypadSettings.Config();
    private volatile boolean mInteractive;
    private Context mResourceContext;
    private ScreenshotHelper mScreenshotHelper;
    private Class<?> mInputMethodServiceClass;
    private Method mGetInputMethodService;
    private Method mIsFocusedEditorEditable;
    private boolean mEditorFocusQueryInitialized;
    private final Runnable mBacklightOff = () ->
            runSafely(KeypadBacklightManager::turnOff);
    private final Runnable mRefreshBacklight = () -> runSafely(this::refreshBacklight);

    public T508NKeyHandler(Context context) {
        mContext = context;
        HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        mHandler = new Handler(thread.getLooper());
        ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                runSafely(T508NKeyHandler.this::reloadSettings);
            }
        };
        runSafely(() -> {
            PowerManager power = context.getSystemService(PowerManager.class);
            mInteractive = power != null && power.isInteractive();
        });
        for (String key : KeypadSettings.allKeys()) {
            runSafely(() -> context.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(key), false, observer, UserHandle.USER_SYSTEM));
        }
        runSafely(() -> {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_LOCKED_BOOT_COMPLETED);
            filter.addAction(Intent.ACTION_BOOT_COMPLETED);
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiverContext, Intent intent) {
                    runSafely(() -> {
                        if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                            mInteractive = false;
                            mHandler.removeCallbacks(mRefreshBacklight);
                            mHandler.removeCallbacks(mBacklightOff);
                            synchronized (mLock) {
                                cancelGesturesLocked();
                            }
                            KeypadBacklightManager.turnOff();
                        } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                            mInteractive = true;
                            refreshBacklight();
                        } else {
                            reloadSettings();
                        }
                    });
                }
            }, filter, null, mHandler, Context.RECEIVER_NOT_EXPORTED);
        });
        mHandler.post(() -> runSafely(this::reloadSettings));
    }

    @Override
    public KeyEvent handleKeyEvent(KeyEvent event) {
        try {
            if (event == null || !isPhysicalKey(event)) {
                return event;
            }
            synchronized (mLock) {
                return handlePhysicalKeyLocked(event);
            }
        } catch (Throwable error) {
            Log.e(TAG, "Key handling failed", error);
            return event != null && event.getScanCode() == 148 ? null : event;
        }
    }

    private static boolean isPhysicalKey(KeyEvent event) {
        // Synthetic shortcut events use scan code 0 and cannot recurse through this handler.
        if (event.getDeviceId() < 0 || event.getScanCode() == 0
                || (event.getFlags() & (KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_FALLBACK)) != 0) {
            return false;
        }
        InputDevice device = event.getDevice();
        return device != null && !device.isVirtual() && !device.isExternal();
    }

    private KeyEvent handlePhysicalKeyLocked(KeyEvent event) {
        KeypadSettings.KeySpec key = KeypadSettings.forEvent(event);
        if (key == null) {
            // Unmapped keys belong exclusively to normal Android policy.
            return event;
        }
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP;
        if (down && mInteractive && mConfig.backlightPercent > 0) {
            mHandler.removeCallbacks(mRefreshBacklight);
            mHandler.post(mRefreshBacklight);
        }
        if (!down && !up) {
            return event;
        }
        // Only the rear key can execute a shortcut while the display is off.
        if (!mInteractive && !"rear".equals(key.id) && !mPresses.containsKey(key.id)) {
            return defaultSoftkeyEvent(event, mConfig.action(key, false));
        }
        if (key.keyCode == KeyEvent.KEYCODE_POUND && isFocusedEditorEditable()) {
            Press pending = mPresses.remove(key.id);
            if (pending != null) {
                cancelTimer(pending);
            }
            return event;
        }
        Press press = mPresses.get(key.id);
        // Pair repeats and release with the initial Delete even if focus or settings change.
        if (press != null && press.matches(event) && press.smartDelete) {
            injectDeleteKey(event);
            if (up) {
                mPresses.remove(key.id);
            }
            return null;
        }
        if (down && event.getRepeatCount() == 0
                && (press == null || !press.matches(event))) {
            if (press != null) {
                cancelTimer(press);
                mPresses.remove(key.id);
            }
            KeypadSettings.Config config = mConfig;
            String shortAction = config.action(key, false);
            if (config.rightSoftkeySmartDel && event.getScanCode() == 158
                    && "default".equals(shortAction)
                    && (isFocusedEditorEditable() || isKeyguardLocked())
                    && injectDeleteKey(event)) {
                press = new Press(key, event, shortAction, "none", "", 0);
                press.smartDelete = true;
                mPresses.put(key.id, press);
                return null;
            }
            boolean hashRinger = key.keyCode == KeyEvent.KEYCODE_POUND && config.hashRinger;
            boolean starUnlock = key.keyCode == KeyEvent.KEYCODE_STAR
                    && config.starUnlock && isKeyguardLocked();
            String longAction = longAction(key, config, hashRinger, starUnlock);
            boolean hasLong = (!"default".equals(longAction) && !"none".equals(longAction))
                    || hashRinger || starUnlock;
            String number = key.digit() > 0 ? config.number(key.digit()) : "";
            if (!hasLong) {
                if ("default".equals(shortAction)) {
                    return defaultSoftkeyEvent(event, shortAction);
                }
                // Defer custom short actions until release, without installing a hold timer.
                press = new Press(key, event, shortAction, longAction, number, 0);
                mPresses.put(key.id, press);
                return null;
            }
            long delay = "star".equals(key.id) || "pound".equals(key.id) ? 600 : 800;
            press = new Press(key, event, shortAction, longAction, number, delay);
            Press held = press;
            if (!"default".equals(longAction)) {
                press.timeout = () -> runSafely(() -> {
                    synchronized (mLock) {
                        if (mPresses.get(held.key.id) == held && !held.cancelled) {
                            fireLongPressLocked(held);
                        }
                    }
                });
                mHandler.postAtTime(press.timeout, press.deadline);
            }
            mPresses.put(key.id, press);
        }
        if (press == null || !press.matches(event)) {
            return defaultSoftkeyEvent(event, mConfig.action(key, false));
        }
        if (up) {
            cancelTimer(press);
            mPresses.remove(key.id);
            if (!event.isCanceled() && !press.cancelled && !press.longFired && !press.shortFired) {
                if (press.timeout != null && event.getEventTime() >= press.deadline) {
                    fireLongPressLocked(press);
                } else if (!"default".equals(press.shortAction)) {
                    postAction(press.shortAction, press.number);
                }
            }
        }
        return !"default".equals(press.shortAction) || press.longFired
                ? null : defaultSoftkeyEvent(event, press.shortAction);
    }

    private static KeyEvent defaultSoftkeyEvent(KeyEvent event, String shortAction) {
        if (!"default".equals(shortAction)) {
            return event;
        }
        int keyCode;
        switch (event.getScanCode()) {
            case 139:
                keyCode = KeyEvent.KEYCODE_BACK;
                break;
            case 158:
                keyCode = KeyEvent.KEYCODE_MENU;
                break;
            default:
                return event;
        }
        if (event.getKeyCode() == keyCode) {
            return event;
        }
        // Normalize only outgoing events; press matching keeps the vendor keycode.
        return new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), keyCode,
                event.getRepeatCount(), event.getMetaState(), event.getDeviceId(),
                event.getScanCode(), event.getFlags(), event.getSource());
    }

    private String longAction(KeypadSettings.KeySpec key, KeypadSettings.Config config,
            boolean hashRinger, boolean starUnlock) {
        String action = config.action(key, true);
        if (!"default".equals(action) && !"none".equals(action)) {
            return action;
        }
        if (starUnlock) {
            return "unlock_keyguard";
        }
        if (hashRinger) {
            return "ringer_cycle";
        }
        if ("default".equals(action) && key.digit() > 0 && !config.number(key.digit()).isEmpty()) {
            return "speed_dial";
        }
        return action;
    }

    private boolean isFocusedEditorEditable() {
        try {
            if (!mEditorFocusQueryInitialized) {
                mEditorFocusQueryInitialized = true;
                // Reflect the internal service so this APK also builds before the platform patch.
                Class<?> inputMethod = Class.forName(
                        "com.android.server.inputmethod.InputMethodManagerInternal");
                Method getService = Class.forName("com.android.server.LocalServices")
                        .getMethod("getService", Class.class);
                Method isEditable = inputMethod.getMethod("isFocusedEditorEditable");
                mInputMethodServiceClass = inputMethod;
                mGetInputMethodService = getService;
                mIsFocusedEditorEditable = isEditable;
            }
            if (mGetInputMethodService == null || mIsFocusedEditorEditable == null) {
                return false;
            }
            Object service = mGetInputMethodService.invoke(null, mInputMethodServiceClass);
            return service != null && Boolean.TRUE.equals(mIsFocusedEditorEditable.invoke(service));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private boolean injectDeleteKey(KeyEvent event) {
        KeyEvent delete = new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(),
                KeyEvent.KEYCODE_DEL, event.getRepeatCount(), event.getMetaState(),
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, event.getFlags() | KeyEvent.FLAG_FROM_SYSTEM,
                event.getSource());
        try {
            InputManager input = mContext.getSystemService(InputManager.class);
            if (input != null
                    && input.injectInputEvent(delete, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC)) {
                return true;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not inject Delete key", e);
            return false;
        }
        Log.w(TAG, "Could not inject Delete key");
        return false;
    }

    private boolean isKeyguardLocked() {
        KeyguardManager keyguard = mContext.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked();
    }

    private void fireLongPressLocked(Press press) {
        if (press.key.keyCode == KeyEvent.KEYCODE_POUND && isFocusedEditorEditable()) {
            press.cancelled = true;
            return;
        }
        if (!press.longFired && !press.cancelled) {
            press.longFired = true;
            postAction(press.longAction, press.number);
        }
    }

    private void postAction(String action, String number) {
        if ("none".equals(action) || "default".equals(action)) {
            return;
        }
        mHandler.post(() -> runSafely(() -> {
            try {
                // Ringer changes own their haptics; never buzz before switching to silent.
                if (!"ringer_cycle".equals(action) && !"mute_ringer".equals(action)) {
                    vibrate();
                }
                switch (action) {
                    case "unlock_keyguard":
                        dismissKeyguard();
                        break;
                    case "torch":
                        if (!TorchController.toggleTorch(mContext)) {
                            showToast(R.string.hardware_error);
                        }
                        break;
                    case "camera":
                        launchCamera();
                        break;
                    case "home":
                        injectKey(KeyEvent.KEYCODE_HOME);
                        break;
                    case "back":
                        injectKey(KeyEvent.KEYCODE_BACK);
                        break;
                    case "recents":
                        injectKey(KeyEvent.KEYCODE_APP_SWITCH);
                        break;
                    case "menu":
                        injectKey(KeyEvent.KEYCODE_MENU);
                        break;
                    case "notifications":
                        mContext.getSystemService(StatusBarManager.class).expandNotificationsPanel();
                        break;
                    case "screenshot":
                        if (mScreenshotHelper == null) {
                            mScreenshotHelper = new ScreenshotHelper(mContext);
                        }
                        mScreenshotHelper.takeScreenshot(
                                WindowManager.ScreenshotSource.SCREENSHOT_KEY_OTHER, mHandler, null);
                        break;
                    case "volume_up":
                        adjustVolume(AudioManager.ADJUST_RAISE);
                        break;
                    case "volume_down":
                        adjustVolume(AudioManager.ADJUST_LOWER);
                        break;
                    case "media_play_pause":
                        injectKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                        break;
                    case "mute_ringer":
                        mContext.getSystemService(AudioManager.class)
                                .setRingerMode(AudioManager.RINGER_MODE_SILENT);
                        break;
                    case "ringer_cycle":
                        cycleRingerMode();
                        break;
                    case "dialer":
                        launch(new Intent(Intent.ACTION_DIAL));
                        break;
                    case "speed_dial":
                        launch(new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)));
                        break;
                    default:
                        break;
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not execute " + action, e);
                showToast(R.string.action_error);
            }
        }));
    }

    private void dismissKeyguard() {
        if (!mInteractive || !isKeyguardLocked()) {
            return;
        }
        PowerManager power = mContext.getSystemService(PowerManager.class);
        if (power != null) {
            power.userActivity(SystemClock.uptimeMillis(), PowerManager.USER_ACTIVITY_EVENT_BUTTON, 0);
        }
        try {
            // Same credential-aware dismissal request as a lockscreen swipe; never bypass a PIN.
            WindowManagerGlobal.getWindowManagerService().dismissKeyguard(null, null);
        } catch (RemoteException e) {
            Log.w(TAG, "Could not dismiss keyguard", e);
            showToast(R.string.action_error);
        }
    }

    private void launchCamera() {
        Intent intent = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                .setPackage("com.fih.camera");
        if (intent.resolveActivity(mContext.getPackageManager()) == null) {
            intent.setPackage(null);
        }
        launch(intent);
    }

    private void launch(Intent intent) {
        mContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void injectKey(int keyCode) {
        InputManager input = mContext.getSystemService(InputManager.class);
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            KeyEvent event = new KeyEvent(now, now, action, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                    InputDevice.SOURCE_KEYBOARD);
            if (!input.injectInputEvent(event, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC)) {
                throw new IllegalStateException("Could not inject shortcut key " + keyCode);
            }
        }
    }

    private void adjustVolume(int direction) {
        mContext.getSystemService(AudioManager.class)
                .adjustVolume(direction, AudioManager.FLAG_SHOW_UI);
    }

    private void cycleRingerMode() {
        AudioManager audio = mContext.getSystemService(AudioManager.class);
        int mode = audio.getRingerMode();
        int next = mode == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                : mode == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT
                : AudioManager.RINGER_MODE_NORMAL;
        audio.setRingerMode(next);
        if (next == AudioManager.RINGER_MODE_VIBRATE) {
            vibrate();
        }
        showToast(next == AudioManager.RINGER_MODE_NORMAL ? R.string.ringer_normal
                : next == AudioManager.RINGER_MODE_VIBRATE ? R.string.ringer_vibrate
                : R.string.ringer_silent);
    }

    private void reloadSettings() {
        KeypadSettings.Config config = new KeypadSettings.Config(mContext.getContentResolver());
        synchronized (mLock) {
            mConfig = config;
            cancelGesturesLocked();
        }
        refreshBacklight();
    }

    private void cancelTimer(Press press) {
        if (press.timeout != null) {
            mHandler.removeCallbacks(press.timeout);
        }
    }

    private void cancelGesturesLocked() {
        for (Press press : mPresses.values()) {
            cancelTimer(press);
            press.cancelled = true;
        }
        // Keep consumed presses until release so their ACTION_UP cannot escape.
    }

    private void refreshBacklight() {
        mHandler.removeCallbacks(mBacklightOff);
        KeypadSettings.Config config = mConfig;
        if (!mInteractive || config.backlightPercent == 0) {
            KeypadBacklightManager.turnOff();
            return;
        }
        KeypadBacklightManager.poke(config.backlightPercent);
        if (config.timeoutMs > 0) {
            mHandler.postDelayed(mBacklightOff, config.timeoutMs);
        }
    }

    private void vibrate() {
        runSafely(() -> {
            AudioManager audio = mContext.getSystemService(AudioManager.class);
            if (audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
                return;
            }
            VibratorManager manager = mContext.getSystemService(VibratorManager.class);
            if (manager != null) {
                manager.getDefaultVibrator().vibrate(VibrationEffect.createOneShot(40,
                        VibrationEffect.DEFAULT_AMPLITUDE));
            }
        });
    }

    private void showToast(int message) {
        mUiHandler.post(() -> runSafely(() -> {
            if (mResourceContext == null) {
                try {
                    mResourceContext = mContext.createPackageContext("org.lineageos.keypadparts", 0);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to load KeypadParts resources", e);
                    return;
                }
            }
            Toast.makeText(mContext, mResourceContext.getString(message), Toast.LENGTH_SHORT).show();
        }));
    }

    private static void runSafely(Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            Log.e(TAG, "Hardware key callback failed", error);
        }
    }

    private static final class Press {
        final KeypadSettings.KeySpec key;
        final int deviceId;
        final int keyCode;
        final int scanCode;
        final long downTime;
        final long deadline;
        final String shortAction;
        final String longAction;
        final String number;
        Runnable timeout;
        boolean longFired;
        boolean shortFired;
        boolean cancelled;
        boolean smartDelete;

        Press(KeypadSettings.KeySpec key, KeyEvent event, String shortAction, String longAction,
                String number, long delay) {
            this.key = key;
            deviceId = event.getDeviceId();
            keyCode = event.getKeyCode();
            scanCode = event.getScanCode();
            downTime = event.getDownTime();
            deadline = downTime + delay;
            this.shortAction = shortAction;
            this.longAction = longAction;
            this.number = number;
        }

        boolean matches(KeyEvent event) {
            return deviceId == event.getDeviceId() && keyCode == event.getKeyCode()
                    && scanCode == event.getScanCode() && downTime == event.getDownTime();
        }
    }
}
