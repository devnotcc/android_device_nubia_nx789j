/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.HardwarePropertiesManager;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

public class PerfCoolingFragment extends PreferenceFragmentCompat {
    private static final long REFRESH_MS = 1500;

    private PartsController mController;
    private HardwarePropertiesManager mHardware;
    private Preference mPerfStatus;
    private Preference mFanStatus;
    private HandlerThread mThread;
    private Handler mWorker;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.perf_cooling_settings, rootKey);
        mController = PartsController.get(requireContext());
        mHardware = requireContext().getSystemService(HardwarePropertiesManager.class);
        mPerfStatus = findPreference("perf_status");
        mFanStatus = findPreference("fan_status");
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.nav_perf_cooling_title);
        mThread = new HandlerThread("NubiaPerfUi");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mWorker.post(mRefresh);
    }

    @Override
    public void onPause() {
        super.onPause();
        mThread.quitSafely();
    }

    private float readSkinTemp() {
        try {
            float[] temps = mHardware.getDeviceTemperatures(
                    HardwarePropertiesManager.DEVICE_TEMPERATURE_SKIN,
                    HardwarePropertiesManager.TEMPERATURE_CURRENT);
            float max = 0;
            for (float t : temps) {
                max = Math.max(max, t);
            }
            return max;
        } catch (Exception e) {
            return 0;
        }
    }

    private final Runnable mRefresh = new Runnable() {
        @Override
        public void run() {
            final int level = mController.getFanLevel();
            final int rpm = level > 0 ? mController.readRpm() : 0;
            final float skin = readSkinTemp();
            final float battery = mController.getBatteryTemp() / 10f;
            final boolean batteryHot = mController.isBatteryHot();
            final Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    mPerfStatus.setTitle(batteryHot
                            ? R.string.perf_status_battery_hot : R.string.perf_status_title);
                    mPerfStatus.setSummary(getString(R.string.perf_status_temps, skin, battery));
                    mFanStatus.setSummary(level > 0
                            ? getString(R.string.fan_status_on, level, rpm)
                            : getString(R.string.fan_status_off));
                });
            }
            mWorker.postDelayed(this, REFRESH_MS);
        }
    };
}
