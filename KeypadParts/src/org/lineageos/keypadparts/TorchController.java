// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.ContentResolver;
import android.content.Context;
import android.util.Log;

/** Requests a flashlight toggle from SystemUI. */
public final class TorchController {
    public static final String SETTING_TORCH_TOGGLE_SEQ = "t508n_torch_toggle_seq";

    private TorchController() {}

    public static boolean toggleTorch() {
        return toggleTorch(null);
    }

    public static synchronized boolean toggleTorch(Context context) {
        if (context == null) {
            return false;
        }
        try {
            ContentResolver cr = context.getContentResolver();
            int next = KeypadSettings.getInt(cr, SETTING_TORCH_TOGGLE_SEQ, 0) + 1;
            return KeypadSettings.putInt(cr, SETTING_TORCH_TOGGLE_SEQ, next <= 0 ? 1 : next);
        } catch (RuntimeException e) {
            Log.w("KeypadTorch", "Could not request flashlight toggle", e);
            return false;
        }
    }
}
