/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.format.DateFormat;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import java.util.Calendar;

public class AmbientFragment extends PreferenceFragmentCompat {
    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.ambient_settings, rootKey);
        if (!AmbientController.get(requireContext()).hasPickupSensor()) {
            findPreference(AmbientController.KEY_LIFT).setVisible(false);
        }
        setupTime(AmbientController.KEY_SCHEDULE_START, AmbientController.DEFAULT_START);
        setupTime(AmbientController.KEY_SCHEDULE_END, AmbientController.DEFAULT_END);
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.ambient_category);
    }

    private void setupTime(String key, int def) {
        Preference pref = findPreference(key);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        pref.setSummary(formatTime(prefs.getInt(key, def)));
        pref.setOnPreferenceClickListener(p -> {
            int minutes = prefs.getInt(key, def);
            new TimePickerDialog(requireContext(), (view, hour, minute) -> {
                int value = hour * 60 + minute;
                prefs.edit().putInt(key, value).apply();
                p.setSummary(formatTime(value));
            }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(requireContext())).show();
            return true;
        });
    }

    private String formatTime(int minutes) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, minutes / 60);
        c.set(Calendar.MINUTE, minutes % 60);
        return DateFormat.getTimeFormat(requireContext()).format(c.getTime());
    }
}
