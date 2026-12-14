/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

public class ChargingFragment extends PreferenceFragmentCompat {
    private static final long REFRESH_MS = 1500;

    private PartsController mController;
    private Preference mChargeStatus;
    private HandlerThread mThread;
    private Handler mWorker;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.charging_settings, rootKey);
        mController = PartsController.get(requireContext());
        mChargeStatus = findPreference("charge_status");
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.charge_category);
        mThread = new HandlerThread("NubiaChargeUi");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mWorker.post(mRefresh);
    }

    @Override
    public void onPause() {
        super.onPause();
        mThread.quitSafely();
    }

    private final Runnable mRefresh = new Runnable() {
        @Override
        public void run() {
            final boolean separation = mController.isSeparationActive();
            final int batteryMa = mController.getBatteryCurrentMa();
            final Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    mChargeStatus.setTitle(separation
                            ? R.string.charge_status_active : R.string.charge_status_inactive);
                    mChargeStatus.setSummary(getString(R.string.charge_status_current, batteryMa));
                });
            }
            mWorker.postDelayed(this, REFRESH_MS);
        }
    };
}
