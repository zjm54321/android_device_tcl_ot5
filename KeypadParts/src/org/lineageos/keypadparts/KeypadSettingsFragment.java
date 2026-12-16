// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.ContentResolver;
import android.content.Intent;
import android.os.Bundle;
import android.os.PowerManager;
import android.widget.Toast;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.android.settingslib.widget.SliderPreference;

/** Keypad preferences backed by secure settings. */
public final class KeypadSettingsFragment extends SettingsBasePreferenceFragment {
    private static final String[] REAR_KEYS = {"rear"};
    private static final String[] FUNCTION_KEYS = {"menu", "back", "call"};
    private static final String[] NAVIGATION_KEYS = {"up", "down", "left", "right", "center"};
    private static final String[] NUMBER_KEYS = {
        "1", "2", "3", "4", "5", "6", "7", "8", "9", "0"
    };
    private static final String[] SYMBOL_KEYS = {"star", "pound"};

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.keypad_preferences, rootKey);

        SliderPreference brightness = findPreference(KeypadSettings.BACKLIGHT_LEVEL_PERCENT);
        if (brightness != null) {
            brightness.setMin(0);
            brightness.setMax(100);
            brightness.setSliderIncrement(1);
            brightness.setUpdatesContinuously(true);
            brightness.setShowSliderValue(false);
            brightness.setTickVisible(false);
            brightness.setOnPreferenceChangeListener((preference, value) -> {
                int percent = KeypadBacklightManager.clampPercent((Integer) value);
                if (!saveInt(KeypadSettings.BACKLIGHT_LEVEL_PERCENT, percent)) {
                    return false;
                }
                updateBacklightUi(percent);
                applyBacklight(percent);
                return true;
            });
        }

        ListPreference timeout = findPreference(KeypadSettings.BACKLIGHT_TIMEOUT);
        if (timeout != null) {
            timeout.setOnPreferenceChangeListener((preference, value) ->
                    saveInt(preference.getKey(), Integer.parseInt((String) value)));
        }

        bindSecureSwitch("star_unlock_keyguard", KeypadSettings.STAR_UNLOCK);
        bindSecureSwitch("hash_ringer_cycle", KeypadSettings.HASH_RINGER);
        bindSecureSwitch("right_softkey_smart_del", KeypadSettings.RIGHT_SOFTKEY_SMART_DEL);
        bindSecureSwitch(KeypadSettings.KEY_NAVBAR_TEXT_MODE, KeypadSettings.KEY_NAVBAR_TEXT_MODE);
        bindSecureSwitch(KeypadSettings.KEY_NAVBAR_DPAD_INDICATOR,
                KeypadSettings.KEY_NAVBAR_DPAD_INDICATOR);

        populateCategory("category_rear", REAR_KEYS);
        populateCategory("category_function", FUNCTION_KEYS);
        populateCategory("category_navigation", NAVIGATION_KEYS);
        populateCategory("category_numbers", NUMBER_KEYS);
        populateCategory("category_symbols", SYMBOL_KEYS);

        loadSettings();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSettings();
    }

    private void bindSecureSwitch(String preferenceKey, String settingKey) {
        SwitchPreferenceCompat toggle = findPreference(preferenceKey);
        if (toggle != null) {
            toggle.setOnPreferenceChangeListener((preference, value) ->
                    saveInt(settingKey, (Boolean) value ? 1 : 0));
        }
    }

    private void setSwitchChecked(String preferenceKey, boolean checked) {
        SwitchPreferenceCompat toggle = findPreference(preferenceKey);
        if (toggle != null) {
            toggle.setChecked(checked);
        }
    }

    private void populateCategory(String categoryKey, String[] keyIds) {
        PreferenceCategory category = findPreference(categoryKey);
        if (category == null) {
            return;
        }
        for (String id : keyIds) {
            KeypadSettings.KeySpec key = KeypadSettings.findKey(id);
            if (key == null) {
                continue;
            }
            Preference entry = new Preference(getPreferenceManager().getContext());
            entry.setKey(key.id);
            entry.setTitle(key.title);
            entry.setIconSpaceReserved(false);
            entry.setOnPreferenceClickListener(preference -> {
                startActivity(new Intent(requireContext(), KeypadSettingsActivity.class)
                        .putExtra(KeypadSettingsActivity.EXTRA_KEY, key.id));
                return true;
            });
            category.addPreference(entry);
        }
    }

    private void loadSettings() {
        ContentResolver resolver = resolver();
        KeypadSettings.Config config = new KeypadSettings.Config(resolver);
        SliderPreference brightness = findPreference(KeypadSettings.BACKLIGHT_LEVEL_PERCENT);
        if (brightness != null) {
            brightness.setValue(config.backlightPercent);
        }
        ListPreference timeout = findPreference(KeypadSettings.BACKLIGHT_TIMEOUT);
        if (timeout != null) {
            timeout.setValue(Integer.toString(config.timeoutMs));
        }
        updateBacklightUi(config.backlightPercent);

        setSwitchChecked("star_unlock_keyguard", config.starUnlock);
        setSwitchChecked("hash_ringer_cycle", config.hashRinger);
        setSwitchChecked("right_softkey_smart_del", config.rightSoftkeySmartDel);
        setSwitchChecked(KeypadSettings.KEY_NAVBAR_TEXT_MODE,
                KeypadSettings.getInt(resolver, KeypadSettings.KEY_NAVBAR_TEXT_MODE, 1) != 0);
        setSwitchChecked(KeypadSettings.KEY_NAVBAR_DPAD_INDICATOR,
                KeypadSettings.getInt(resolver, KeypadSettings.KEY_NAVBAR_DPAD_INDICATOR, 1) != 0);

        String[] values = getResources().getStringArray(R.array.action_values);
        String[] labels = getResources().getStringArray(R.array.action_entries);
        for (KeypadSettings.KeySpec key : KeypadSettings.PHYSICAL_KEYS) {
            Preference entry = findPreference(key.id);
            if (entry == null) {
                continue;
            }
            String shortLabel = KeyMappingFragment.actionLabel(
                    requireContext(), key, config.action(key, false), values, labels);
            String longLabel = KeyMappingFragment.actionLabel(
                    requireContext(), key, config.action(key, true), values, labels);
            entry.setSummary(getString(R.string.mapping_summary, shortLabel, longLabel));
        }
    }

    private ContentResolver resolver() {
        return requireContext().getContentResolver();
    }

    private boolean saveInt(String key, int value) {
        try {
            if (KeypadSettings.putInt(resolver(), key, value)) {
                return true;
            }
        } catch (RuntimeException e) {
            // Leave the previous UI value when the provider rejects the write.
        }
        Toast.makeText(requireContext(), R.string.settings_error, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void updateBacklightUi(int percent) {
        SliderPreference brightness = findPreference(KeypadSettings.BACKLIGHT_LEVEL_PERCENT);
        if (brightness != null) {
            brightness.setSummary(percent == 0 ? getString(R.string.backlight_off)
                    : getString(R.string.backlight_percent, percent));
        }
        ListPreference timeout = findPreference(KeypadSettings.BACKLIGHT_TIMEOUT);
        if (timeout != null) {
            timeout.setEnabled(percent > 0);
        }
    }

    private void applyBacklight(int percent) {
        PowerManager power = requireContext().getSystemService(PowerManager.class);
        boolean applied = percent > 0 && power != null && power.isInteractive()
                ? KeypadBacklightManager.poke(percent) : KeypadBacklightManager.turnOff();
        if (!applied) {
            Toast.makeText(requireContext(), R.string.hardware_error, Toast.LENGTH_SHORT).show();
        }
    }
}
