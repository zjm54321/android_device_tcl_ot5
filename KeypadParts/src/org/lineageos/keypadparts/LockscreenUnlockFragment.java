// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.ContentResolver;
import android.os.Bundle;
import android.widget.Toast;

import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

/** Lockscreen settings entry for toggling long-press * unlock. */
public final class LockscreenUnlockFragment extends SettingsBasePreferenceFragment {
    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.lockscreen_unlock_preferences, rootKey);
        SwitchPreferenceCompat toggle = findPreference(KeypadSettings.STAR_UNLOCK);
        if (toggle != null) {
            toggle.setOnPreferenceChangeListener((preference, value) ->
                    saveInt(preference.getKey(), (Boolean) value ? 1 : 0));
        }
        loadSettings();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSettings();
    }

    private void loadSettings() {
        KeypadSettings.Config config = new KeypadSettings.Config(resolver());
        SwitchPreferenceCompat toggle = findPreference(KeypadSettings.STAR_UNLOCK);
        if (toggle != null) {
            toggle.setChecked(config.starUnlock);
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
            // Keep the previous UI state if the provider rejects the write.
        }
        Toast.makeText(requireContext(), R.string.settings_error, Toast.LENGTH_SHORT).show();
        return false;
    }
}
