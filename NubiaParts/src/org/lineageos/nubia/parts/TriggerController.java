/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.SystemProperties;
import android.view.WindowManager;

import java.util.Locale;

/**
 * Drives the two aw9620x capacitive shoulder trigger sensors (sar0, sar1) and
 * publishes touch-mapping properties consumed by PhoneWindowManager.
 */
public class TriggerController {
    private static final String TAG = "NubiaParts.Triggers";

    static final String KEY_MODE = "trigger_mode";
    static final String KEY_ACTION = "trigger_action";
    static final String KEY_SENSITIVITY = "trigger_sensitivity";
    static final String KEY_SWAP = "trigger_swap";

    static final String KEY_LX_NORM = "trigger_lx_norm";
    static final String KEY_LY_NORM = "trigger_ly_norm";
    static final String KEY_RX_NORM = "trigger_rx_norm";
    static final String KEY_RY_NORM = "trigger_ry_norm";

    static final float DEFAULT_LX = 0.20f;
    static final float DEFAULT_LY = 0.30f;
    static final float DEFAULT_RX = 0.80f;
    static final float DEFAULT_RY = 0.30f;

    private static final String PROP_HW_MODE = "sys.nubia.trigger_hw_mode";
    private static final String PROP_HW_SENS = "sys.nubia.trigger_hw_sens";
    private static final String PROP_HW_CALI = "sys.nubia.trigger_hw_cali";
    private static final String PROP_MAP = "sys.nubia.trigger_map";
    private static final String PROP_SWAP = "sys.nubia.trigger_swap";
    private static final String PROP_COORDS = "sys.nubia.trigger_coords";

    private final Context mContext;
    private final SharedPreferences mPrefs;

    private int mLastMode = -1;
    private int mLastSens = -1;
    private long mCaliTick;
    private boolean mActive;

    TriggerController(Context context, SharedPreferences prefs) {
        mContext = context;
        mPrefs = prefs;
    }

    boolean isTriggersActive() {
        return mActive;
    }

    void apply(boolean screenOn, boolean inGame, boolean sliderOn) {
        String mode = mPrefs.getString(KEY_MODE, "off");
        boolean active = screenOn && ("always".equals(mode)
                || ("gaming".equals(mode) && (inGame || sliderOn)));
        mActive = active;

        int hwMode = active ? 1 : 3; // 1 = Active, 3 = Deep Sleep
        if (hwMode != mLastMode) {
            mLastMode = hwMode;
            SystemProperties.set(PROP_HW_MODE, String.valueOf(hwMode));
        }

        if (active) {
            int sens = parseSens(mPrefs.getString(KEY_SENSITIVITY, "2"));
            if (sens != mLastSens) {
                mLastSens = sens;
                SystemProperties.set(PROP_HW_SENS, String.valueOf(sens));
            }
        }

        boolean touchMap = active && "touch".equals(mPrefs.getString(KEY_ACTION, "touch"));
        SystemProperties.set(PROP_MAP, touchMap ? "1" : "0");
        SystemProperties.set(PROP_SWAP, mPrefs.getBoolean(KEY_SWAP, false) ? "1" : "0");
        updateCoords();
    }

    void updateCoords() {
        Rect bounds = mContext.getSystemService(WindowManager.class)
                .getMaximumWindowMetrics().getBounds();
        float w = Math.max(1, bounds.width());
        float h = Math.max(1, bounds.height());
        float lx = clamp01(mPrefs.getFloat(KEY_LX_NORM, DEFAULT_LX)) * w;
        float ly = clamp01(mPrefs.getFloat(KEY_LY_NORM, DEFAULT_LY)) * h;
        float rx = clamp01(mPrefs.getFloat(KEY_RX_NORM, DEFAULT_RX)) * w;
        float ry = clamp01(mPrefs.getFloat(KEY_RY_NORM, DEFAULT_RY)) * h;
        SystemProperties.set(PROP_COORDS,
                String.format(Locale.US, "%.1f,%.1f,%.1f,%.1f", lx, ly, rx, ry));
    }

    boolean calibrate() {
        SystemProperties.set(PROP_HW_CALI, Long.toString(++mCaliTick));
        return true;
    }

    private static int parseSens(String s) {
        if ("1".equals(s)) return 1;
        if ("3".equals(s)) return 3;
        return 2;
    }

    private static float clamp01(float v) {
        return Math.max(0.02f, Math.min(0.98f, v));
    }
}
