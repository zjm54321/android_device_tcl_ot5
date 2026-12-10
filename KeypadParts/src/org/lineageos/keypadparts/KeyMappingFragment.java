// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

/** Per-key short/long press and optional speed-dial editor with Expressive styling. */
public final class KeyMappingFragment extends SettingsBasePreferenceFragment {
    private KeypadSettings.KeySpec mKey;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        mKey = KeypadSettings.findKey(requireArguments().getString(KeypadSettingsActivity.EXTRA_KEY));
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
        setPreferenceScreen(screen);
        if (mKey == null) {
            return;
        }
        KeypadSettings.Config config =
                new KeypadSettings.Config(requireContext().getContentResolver());
        addAction(screen, false, config);
        addAction(screen, true, config);
        if (mKey.digit() > 0) {
            EditTextPreference number = new EditTextPreference(
                    getPreferenceManager().getContext());
            number.setKey(KeypadSettings.speedDialKey(mKey.digit()));
            number.setPersistent(false);
            number.setIconSpaceReserved(false);
            number.setTitle(R.string.speed_dial_title);
            number.setDialogTitle(R.string.speed_dial_title);
            number.setText(config.number(mKey.digit()));
            number.setOnBindEditTextListener(editText ->
                    editText.setInputType(InputType.TYPE_CLASS_PHONE));
            number.setSummaryProvider((Preference.SummaryProvider<EditTextPreference>) preference -> {
                String text = preference.getText();
                String trimmed = text == null ? "" : text.trim();
                return trimmed.isEmpty() ? getString(R.string.speed_dial_disabled) : trimmed;
            });
            number.setOnPreferenceChangeListener((preference, value) ->
                    saveString(preference.getKey(), ((String) value).trim()));
            screen.addPreference(number);
        }
    }

    private void addAction(PreferenceScreen screen, boolean longPress, KeypadSettings.Config config) {
        ListPreference action = new ListPreference(getPreferenceManager().getContext());
        action.setKey(mKey.actionKey(longPress));
        action.setPersistent(false);
        action.setIconSpaceReserved(false);
        action.setTitle(longPress ? R.string.long_press : R.string.short_press);
        action.setDialogTitle(action.getTitle());
        action.setEntries(actionEntries(requireContext(), mKey));
        action.setEntryValues(R.array.action_values);
        action.setValue(config.action(mKey, longPress));
        action.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        action.setOnPreferenceChangeListener((preference, value) ->
                saveString(preference.getKey(), (String) value));
        screen.addPreference(action);
    }

    static String defaultKeyName(Context context, KeypadSettings.KeySpec key) {
        switch (key.id) {
            case "rear":
                return "SOS";
            case "menu":
                return context.getString(R.string.action_menu);
            case "back":
                return context.getString(R.string.action_back);
            case "call":
                return context.getString(R.string.key_name_call);
            case "star":
                return "*";
            case "pound":
                return "#";
            default:
                return context.getString(key.title);
        }
    }

    static String defaultActionLabel(Context context, KeypadSettings.KeySpec key) {
        return context.getString(R.string.action_default_format, defaultKeyName(context, key));
    }

    static CharSequence[] actionEntries(Context context, KeypadSettings.KeySpec key) {
        String[] values = context.getResources().getStringArray(R.array.action_values);
        String[] labels = context.getResources().getStringArray(R.array.action_entries);
        CharSequence[] entries = new CharSequence[labels.length];
        for (int i = 0; i < labels.length; i++) {
            entries[i] = i < values.length && "default".equals(values[i])
                    ? defaultActionLabel(context, key) : labels[i];
        }
        return entries;
    }

    static String actionLabel(Context context, KeypadSettings.KeySpec key, String action,
            String[] values, String[] labels) {
        if ("default".equals(action)) {
            return defaultActionLabel(context, key);
        }
        for (int i = 0; i < values.length && i < labels.length; i++) {
            if (values[i].equals(action)) {
                return labels[i];
            }
        }
        return action;
    }

    private boolean saveString(String key, String value) {
        try {
            if (KeypadSettings.putString(requireContext().getContentResolver(), key, value)) {
                return true;
            }
        } catch (RuntimeException e) {
            // Keep the previous value if the provider rejects this write.
        }
        Toast.makeText(requireContext(), R.string.settings_error, Toast.LENGTH_SHORT).show();
        return false;
    }
}
