# KeypadParts

Platform-signed privileged `system_ext` app for TCL T508N keypad backlight,
stock-style lockscreen unlock and physical-key customization. Settings use
primary-user `Settings.Secure` keys, including `keypad_backlight_level_pct` for
backlight brightness and `t508n_` keys for the other controls.

## Device integration

Add `KeypadParts` to `PRODUCT_PACKAGES` and append matching Lineage framework
overlay entries to `config_deviceKeyHandlerLibs` and
`config_deviceKeyHandlerClasses`:

```
/system_ext/priv-app/KeypadParts/KeypadParts.apk
org.lineageos.keypadparts.T508NKeyHandler
```

The ProGuard rule keeps the reflection entry point. The handler and helpers use
only platform APIs; SettingsLib/AndroidX are used only by the settings activities.
Device ownership/mode and SELinux policy must permit system-server access to:

* `/sys/class/leds/keyboard-backlight/brightness` (0–127)
* `/sys/class/leds/torch/brightness` (0/1)

SystemUI owns the official flashlight tile. This app has no torch switch or tile.
`TorchController` reads the actual brightness node on every physical-key toggle,
then writes 1 or 0, so it respects changes made by SystemUI.

## Defaults and behavior

* Keypad backlight: 0–100% slider, default 50% (64/127), auto-off 10 seconds.
  Zero disables the backlight and its timeout control; key presses do not wake it.
  The percent setting is migrated once from the old enable/raw-brightness keys.
  Screen-off
  immediately cancels its timer and turns it off; physical key-down/screen-on
  restores the configured level. Timeouts 0 and -1 follow the screen.
* Long * unlock: enabled, 600 ms, only while screen-on and Keyguard locked. It
  calls `IWindowManager.dismissKeyguard(null, null)` after user activity, like a
  lockscreen swipe. Secure credentials remain required. No independent keyboard
  blocker, session lock, overlay or lock-status toast is used.
* Long # ringer cycle: optional and enabled, 600 ms, Ring → Vibrate → Silent.
* Both built-in shortcuts apply when the respective long action is `default`;
  choosing an explicit custom action overrides the built-in shortcut.
* SOS key (scan 148): short `none`, long `torch` (800 ms); both are customizable.
* Left/Back: short `default`, long `recents`; Right/Menu: short `default`, long
  `home`; Call: short `default`, long `none`. Right acts as Delete while typing
  when smart Delete is enabled and its short action is `default`.
* D-pad/OK and numbers 0–9: both actions `default`,
  preserving normal navigation and repeats until explicitly remapped.
* The 20 front keypad keys and dedicated SOS key have their own short/long
  preference pages. Native volume events are not remapped, and there are no
  physical camera/focus key definitions. Digits 1–9 support an optional speed-dial number
  when the long action is `default`; blank disables speed dial.
* Custom short actions consume physical down/repeats/up and execute on release.
  A configured custom long action consumes its repeats/release after firing.
  Default short presses are delivered immediately; that initial key-down cannot
  be retracted after a long action fires. With a remapped short action and a
  `default` long action, no separate hold action is installed.
* Camera prefers `com.fih.camera` for the standard still-image camera action,
  falling back to the system camera resolver. Other shortcuts use standard
  system key events, StatusBarManager, ScreenshotHelper and AudioManager.
* Synthetic events have virtual device ID/scan code 0 and cannot recurse into
  physical-key remapping. Hangup/Power always remains unmodified.
* All 56 secure keys are observed and cached. Provider reads, hardware writes and
  actions run on a dedicated HandlerThread; policy dispatch never queries the
  settings database. Screen-off/settings changes cancel pending holds.

## API notes

Uses the tree's DeviceKeyHandler, KeyguardManager, WindowManagerGlobal,
InputManager injection, ScreenshotHelper, flagged receiver registration and
VibratorManager APIs. These hidden platform APIs require `platform_apis: true`;
shortcut execution occurs in `system_server`, not an exported app service.
Only `WRITE_SECURE_SETTINGS` belongs in the privapp allowlist. No camera
permission is needed merely to launch the camera activity.

Full Android compilation and on-device validation are left to device integration.
