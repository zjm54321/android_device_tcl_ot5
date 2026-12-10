// SPDX-License-Identifier: Apache-2.0
package org.lineageos.keypadparts;

import android.util.Log;

import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Physical-key helper; SystemUI owns the official flashlight tile. */
public final class TorchController {
    public static final String TORCH_PATH = "/sys/class/leds/torch/brightness";

    private TorchController() {}

    /** Read the actual node on every toggle so changes by SystemUI are respected. */
    public static synchronized boolean toggleTorch() {
        try {
            boolean enabled;
            try (BufferedReader reader = new BufferedReader(new FileReader(TORCH_PATH))) {
                String line = reader.readLine();
                if (line == null) {
                    return false;
                }
                enabled = Integer.parseInt(line.trim()) > 0;
            }
            try (FileOutputStream stream = new FileOutputStream(TORCH_PATH)) {
                stream.write((enabled ? "0\n" : "1\n").getBytes(StandardCharsets.US_ASCII));
            }
            return true;
        } catch (IOException | SecurityException | NumberFormatException e) {
            Log.w("KeypadTorch", "Could not toggle hardware flashlight", e);
            return false;
        }
    }
}
