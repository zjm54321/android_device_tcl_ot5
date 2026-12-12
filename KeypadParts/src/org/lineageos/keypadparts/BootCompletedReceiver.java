// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;

public final class BootCompletedReceiver extends BroadcastReceiver {
    private static final String TAG = "KeypadParts";
    private static final Uri LINEAGE_SYSTEM_URI = Uri.parse("content://lineagesettings/system");
    private static final String KEY_NAV_BAR_HINT = "navigation_bar_hint";
    private static final String KEY_KSU_PRELOADED = "ot5_ksu_preloaded";
    private static final String KSU_PACKAGE = "com.rifsxd.ksunext";
    private static final String KSU_APK = "/product/etc/preload/KernelSU-Next.apk";
    private static final String ACTION_KSU_INSTALL_STATUS =
            "org.lineageos.keypadparts.action.KSU_INSTALL_STATUS";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            // The private install-status callback is deliberately a no-op.
            return;
        }
        ContentResolver cr = context.getContentResolver();
        try {
            KeypadSettings.Config config = new KeypadSettings.Config(cr);
            PowerManager power = context.getSystemService(PowerManager.class);
            if (config.backlightPercent > 0 && power != null && power.isInteractive()) {
                KeypadBacklightManager.poke(config.backlightPercent);
            } else {
                KeypadBacklightManager.turnOff();
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not apply boot backlight", e);
        }

        // Default LineageOS's official "Navigation bar hint" switch to OFF on first boot only,
        // without hardcoding 0dp dimens so users can re-enable the pill anytime in Gesture settings.
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            try {
                Bundle getResult = cr.call(LINEAGE_SYSTEM_URI, "GET_system", KEY_NAV_BAR_HINT, null);
                String current = (getResult != null) ? getResult.getString("value") : null;
                if (current == null) {
                    Bundle args = new Bundle();
                    args.putString("value", "0");
                    cr.call(LINEAGE_SYSTEM_URI, "PUT_system", KEY_NAV_BAR_HINT, args);
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not initialize default navigation_bar_hint", e);
            }
            preloadKernelSuOnce(context);
        }
    }

    private void preloadKernelSuOnce(Context context) {
        try {
            if (Settings.Secure.getInt(context.getContentResolver(), KEY_KSU_PRELOADED, 0) == 1) {
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read KernelSU preload marker", e);
            return;
        }

        PendingResult pending = goAsync();
        try {
            new Thread(() -> {
                try {
                    installKernelSu(context);
                } catch (Exception e) {
                    Log.w(TAG, "Could not preload KernelSU-Next", e);
                } finally {
                    pending.finish();
                }
            }, "KeypadPartsPreload").start();
        } catch (RuntimeException e) {
            pending.finish();
            Log.w(TAG, "Could not start KernelSU preload", e);
        }
    }

    private static void installKernelSu(Context context) throws IOException {
        ContentResolver cr = context.getContentResolver();
        File apk = new File(KSU_APK);
        if (!apk.isFile()) {
            markKernelSuPreloaded(cr);
            return;
        }
        PackageManager packages = context.getPackageManager();
        try {
            packages.getPackageInfo(KSU_PACKAGE, 0);
            markKernelSuPreloaded(cr);
            return;
        } catch (PackageManager.NameNotFoundException e) {
            // Install the preload only when the package is absent.
        }

        PackageInstaller installer = packages.getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(KSU_PACKAGE);
        int sessionId = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            try (FileInputStream input = new FileInputStream(apk);
                    OutputStream output = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                session.fsync(output);
            }
            Intent status = new Intent(context, BootCompletedReceiver.class)
                    .setAction(ACTION_KSU_INSTALL_STATUS);
            PendingIntent callback = PendingIntent.getBroadcast(context, sessionId, status,
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            session.commit(callback.getIntentSender());
            committed = true;
            markKernelSuPreloaded(cr);
        } finally {
            if (!committed) {
                try {
                    installer.abandonSession(sessionId);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not abandon KernelSU preload session", e);
                }
            }
        }
    }

    private static void markKernelSuPreloaded(ContentResolver cr) {
        if (!Settings.Secure.putInt(cr, KEY_KSU_PRELOADED, 1)) {
            Log.w(TAG, "Could not save KernelSU preload marker");
        }
    }
}
