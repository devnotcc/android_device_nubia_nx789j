/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.widget.Toast;

import androidx.preference.PreferenceFragmentCompat;

public class TriggersFragment extends PreferenceFragmentCompat {
    private PartsController mController;
    private HandlerThread mThread;
    private Handler mWorker;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.triggers_settings, rootKey);
        mController = PartsController.get(requireContext());

        findPreference("trigger_position").setOnPreferenceClickListener(p -> {
            TriggerOverlay.show(requireContext(), mController.getTriggers());
            return true;
        });
        findPreference("trigger_calibrate").setOnPreferenceClickListener(p -> {
            final Activity activity = requireActivity();
            mWorker.post(() -> {
                boolean ok = mController.getTriggers().calibrate();
                activity.runOnUiThread(() -> Toast.makeText(activity,
                        ok ? R.string.trigger_calibrate_ok : R.string.trigger_calibrate_fail,
                        Toast.LENGTH_SHORT).show());
            });
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.nav_triggers_title);
        mThread = new HandlerThread("NubiaTriggerUi");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
    }

    @Override
    public void onPause() {
        super.onPause();
        mThread.quitSafely();
    }
}
