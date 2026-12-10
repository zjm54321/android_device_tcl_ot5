// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.util.Log;

public final class BootCompletedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        try {
            KeypadSettings.Config config = new KeypadSettings.Config(context.getContentResolver());
            PowerManager power = context.getSystemService(PowerManager.class);
            HardwareControl.setKeypadBacklight(
                    config.backlightEnabled && power != null && power.isInteractive()
                            ? config.brightness : 0);
        } catch (Exception e) {
            Log.w("KeypadParts", "Could not apply boot backlight", e);
        }
    }
}
