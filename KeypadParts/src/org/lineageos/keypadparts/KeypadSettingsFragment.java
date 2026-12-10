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
import androidx.preference.SeekBarPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

/** Native Material 3 Expressive keypad preferences backed by secure settings. */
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

        SwitchPreferenceCompat enabled = findPreference(KeypadSettings.BACKLIGHT_ENABLED);
        if (enabled != null) {
            enabled.setOnPreferenceChangeListener((preference, value) -> {
                if (!saveInt(preference.getKey(), (Boolean) value ? 1 : 0)) {
                    return false;
                }
                applyBacklight();
                return true;
            });
        }

        SeekBarPreference brightness = findPreference(KeypadSettings.BACKLIGHT_BRIGHTNESS);
        if (brightness != null) {
            brightness.setOnPreferenceChangeListener((preference, value) -> {
                if (!saveInt(preference.getKey(), (Integer) value)) {
                    return false;
                }
                applyBacklight();
                return true;
            });
        }

        ListPreference timeout = findPreference(KeypadSettings.BACKLIGHT_TIMEOUT);
        if (timeout != null) {
            timeout.setOnPreferenceChangeListener((preference, value) ->
                    saveInt(preference.getKey(), Integer.parseInt((String) value)));
        }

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
        KeypadSettings.Config config = new KeypadSettings.Config(resolver());
        SwitchPreferenceCompat enabled = findPreference(KeypadSettings.BACKLIGHT_ENABLED);
        if (enabled != null) {
            enabled.setChecked(config.backlightEnabled);
        }
        SeekBarPreference brightness = findPreference(KeypadSettings.BACKLIGHT_BRIGHTNESS);
        if (brightness != null) {
            brightness.setValue(config.brightness);
        }
        ListPreference timeout = findPreference(KeypadSettings.BACKLIGHT_TIMEOUT);
        if (timeout != null) {
            timeout.setValue(Integer.toString(config.timeoutMs));
        }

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

    private void applyBacklight() {
        KeypadSettings.Config config = new KeypadSettings.Config(resolver());
        PowerManager power = requireContext().getSystemService(PowerManager.class);
        int level = config.backlightEnabled && power != null && power.isInteractive()
                ? config.brightness : 0;
        if (!HardwareControl.setKeypadBacklight(level)) {
            Toast.makeText(requireContext(), R.string.hardware_error, Toast.LENGTH_SHORT).show();
        }
    }
}
