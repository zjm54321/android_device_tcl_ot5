// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.os.Bundle;

import androidx.fragment.app.Fragment;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

public final class KeypadSettingsActivity extends CollapsingToolbarBaseActivity {
    public static final String EXTRA_KEY = "key";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        KeypadSettings.KeySpec key = KeypadSettings.findKey(getIntent().getStringExtra(EXTRA_KEY));
        setTitle(key == null ? R.string.app_name : key.title);
        if (savedInstanceState == null) {
            Fragment fragment;
            if (key == null) {
                fragment = new KeypadSettingsFragment();
            } else {
                fragment = new KeyMappingFragment();
                Bundle arguments = new Bundle();
                arguments.putString(EXTRA_KEY, key.id);
                fragment.setArguments(arguments);
            }
            getSupportFragmentManager().beginTransaction()
                    .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame, fragment)
                    .commit();
        }
    }
}
