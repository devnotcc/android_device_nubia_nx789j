/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.HardwarePropertiesManager;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

/** Main Material You dashboard for RedMagic Tools. */
public class PartsFragment extends PreferenceFragmentCompat {
    private static final long REFRESH_MS = 1500;

    private PartsController mController;
    private HardwarePropertiesManager mHardware;
    private HandlerThread mThread;
    private Handler mWorker;

    private Preference mHeaderPref;
    private Preference mNavPerfCooling;
    private Preference mNavRgb;
    private Preference mNavTriggers;
    private Preference mNavCharging;
    private Preference mLinuxBoot;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.parts_dashboard, rootKey);
        mController = PartsController.get(requireContext());
        mHardware = requireContext().getSystemService(HardwarePropertiesManager.class);

        mHeaderPref = findPreference("dashboard_header");
        mHeaderPref.setLayoutResource(R.layout.dashboard_header);
        mNavPerfCooling = findPreference("nav_perf_cooling");
        mNavRgb = findPreference("nav_rgb");
        mNavTriggers = findPreference("nav_triggers");
        mNavCharging = findPreference("nav_charging");
        mLinuxBoot = findPreference("linux_boot");
        mLinuxBoot.setOnPreferenceClickListener(p -> {
            confirmLinuxBoot();
            return true;
        });
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setDivider(null);
        setDividerHeight(0);
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.app_name);
        mThread = new HandlerThread("NubiaPartsUi");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mWorker.post(mRefresh);
        mWorker.post(this::refreshLinux);
    }

    @Override
    public void onPause() {
        super.onPause();
        mThread.quitSafely();
    }

    private void refreshLinux() {
        final LinuxBoot.State state = LinuxBoot.check();
        final Activity activity = getActivity();
        if (activity == null) return;
        activity.runOnUiThread(() -> {
            mLinuxBoot.setEnabled(state.ready());
            if (state.status == null) {
                mLinuxBoot.setSummary(R.string.linux_unknown);
            } else if (state.ready()) {
                mLinuxBoot.setSummary(state.linuxByDefault()
                        ? R.string.linux_ready_default : R.string.linux_ready);
            } else if (LinuxBoot.NOHOOK.equals(state.status)) {
                mLinuxBoot.setSummary(R.string.linux_nohook);
            } else {
                mLinuxBoot.setSummary(R.string.linux_missing);
            }
        });
    }

    private void confirmLinuxBoot() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.linux_confirm_title)
                .setMessage(R.string.linux_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.linux_confirm_ok, (d, w) -> {
                    mLinuxBoot.setEnabled(false);
                    final Activity activity = requireActivity();
                    mWorker.post(() -> {
                        if (!LinuxBoot.restartIntoDebian(activity)) {
                            activity.runOnUiThread(() -> Toast.makeText(activity,
                                    R.string.linux_failed, Toast.LENGTH_LONG).show());
                            refreshLinux();
                        }
                    });
                })
                .show();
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

    private String shortPerfName(String profile) {
        switch (profile) {
            case PartsController.PERF_ULTRA:       return getString(R.string.perf_mode_short_ultra);
            case PartsController.PERF_EXTREME:     return getString(R.string.perf_mode_short_extreme);
            case "performance":                    return getString(R.string.perf_mode_short_performance);
            default:                               return getString(R.string.perf_mode_short_balanced);
        }
    }

    private String sliderActionLabel(String action) {
        switch (action) {
            case PartsController.SLIDER_DND:   return getString(R.string.slider_action_dnd);
            case PartsController.SLIDER_TORCH: return getString(R.string.slider_action_torch);
            case PartsController.SLIDER_PERF:  return getString(R.string.slider_action_perf);
            case PartsController.SLIDER_FAN:   return getString(R.string.slider_action_fan);
            default:                           return getString(R.string.slider_action_none);
        }
    }

    private static String shortRgbState(String mode) {
        return "off".equals(mode) ? "Off" : "On";
    }

    private final Runnable mRefresh = new Runnable() {
        @Override
        public void run() {
            final boolean slider = mController.isSliderOn();
            final int level = mController.getFanLevel();
            final int rpm = level > 0 ? mController.readRpm() : 0;
            final float skin = readSkinTemp();
            final float battery = mController.getBatteryTemp() / 10f;
            final boolean separation = mController.isSeparationActive();
            final int batteryMa = mController.getBatteryCurrentMa();
            final String profile = mController.getProfile();
            final Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);

                    String perfShort = shortPerfName(profile);
                    String fanShort = level > 0 ? ("L" + level) : getString(R.string.dash_off);
                    mNavPerfCooling.setSummary(
                            getString(R.string.nav_perf_cooling_summary, perfShort, fanShort));

                    String customRgb = prefs.getString(RgbController.KEY_CUSTOM_MODE, "off");
                    if (!"off".equals(customRgb)) {
                        mNavRgb.setSummary(getString(R.string.rgb_cat_custom) + ": " + customRgb);
                    } else {
                        mNavRgb.setSummary(getString(R.string.nav_rgb_summary,
                                shortRgbState(prefs.getString(RgbController.KEY_BACK_MODE, "off")),
                                shortRgbState(prefs.getString(RgbController.KEY_SHOULDER_MODE, "off")),
                                shortRgbState(prefs.getString(RgbController.KEY_FAN_MODE, "off"))));
                    }

                    String trigMode = prefs.getString(TriggerController.KEY_MODE, "off");
                    mNavTriggers.setSummary("off".equals(trigMode)
                            ? getString(R.string.trigger_mode_off)
                            : ("always".equals(trigMode)
                                    ? getString(R.string.trigger_mode_always)
                                    : getString(R.string.trigger_mode_gaming)));

                    mNavCharging.setSummary((separation
                            ? getString(R.string.dash_charging_bypass)
                            : getString(R.string.dash_charging_normal))
                            + " · " + batteryMa + " mA");

                    if (getListView() != null) {
                        View header = getListView().findViewById(R.id.tile_thermal);
                        if (header != null) {
                            View root = (View) header.getParent().getParent();
                            TextView valThermal = root.findViewById(R.id.val_thermal);
                            TextView subThermal = root.findViewById(R.id.sub_thermal);
                            TextView valFan = root.findViewById(R.id.val_fan);
                            TextView subFan = root.findViewById(R.id.sub_fan);
                            TextView valSlider = root.findViewById(R.id.val_slider);
                            TextView subSlider = root.findViewById(R.id.sub_slider);
                            TextView valCharge = root.findViewById(R.id.val_charge);
                            TextView subCharge = root.findViewById(R.id.sub_charge);

                            valThermal.setText(String.format("%.1f °C / %.1f °C", skin, battery));
                            subThermal.setText(perfShort);
                            valFan.setText(level > 0
                                    ? getString(R.string.dash_on) + " (L" + level + ")"
                                    : getString(R.string.dash_off));
                            subFan.setText(rpm + " RPM");
                            valSlider.setText(slider
                                    ? getString(R.string.dash_on)
                                    : getString(R.string.dash_off));
                            subSlider.setText(sliderActionLabel(
                                    prefs.getString(PartsController.KEY_SLIDER_ACTION,
                                            PartsController.SLIDER_FAN)));
                            valCharge.setText(batteryMa + " mA");
                            subCharge.setText(separation
                                    ? getString(R.string.dash_charging_bypass)
                                    : getString(R.string.dash_charging_normal));
                        }
                    }
                });
            }
            mWorker.postDelayed(this, REFRESH_MS);
        }
    };
}
