/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.HardwarePropertiesManager;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import java.util.Locale;

/**
 * Interactive 3D phone controller for RedMagic Tools.
 * Spin the 3D REDMAGIC 10 Pro and tap any hardware component (Left/Right Trigger,
 * Cooling Fan, X Logo, Back Logo, Side Slider, Display, USB-C, Snapdragon 8 Elite CPU,
 * or Battery) to control it live.
 */
public class Phone3DFragment extends Fragment {
    private static final long TELEMETRY_MS = 1200L;
    private static final long LED_SYNC_MS = 80L;

    private static final int[] QUICK_COLORS = {
        0xFF1744, 0xFF6D00, 0xFFD600, 0x00E676,
        0x00E5FF, 0x2979FF, 0xAA00FF, 0xFF00AA, 0xFFFFFF
    };

    private static final String[] HOTSPOT_LABELS = {
        "Left Trigger",
        "Right Trigger",
        "Cooling Fan",
        "X Logo",
        "Back Logo",
        "Side Slider",
        "Display",
        "USB-C",
        "SD 8 Elite",
        "Battery",
    };

    // Outward offsets (in dp) for each floating callout badge relative to its 3D anchor
    private static final float[] BADGE_OFFSET_DP_X = {
        -68f, // 0: Left Trigger
        -68f, // 1: Right Trigger
        -64f, // 2: Cooling Fan
         66f, // 3: X Logo
         86f, // 4: Back Logo (to the right of crest, clear of Right Trigger)
        -66f, // 5: Side Slider
          0f, // 6: Display
          0f, // 7: USB-C
         96f, // 8: SD 8 Elite CPU (bubble to upper-right)
         94f, // 9: Battery (bubble to mid-right)
    };
    private static final float[] BADGE_OFFSET_DP_Y = {
        -10f, // 0: Left Trigger
         10f, // 1: Right Trigger
        -12f, // 2: Cooling Fan
        -16f, // 3: X Logo
          4f, // 4: Back Logo
          0f, // 5: Side Slider
          0f, // 6: Display
         22f, // 7: USB-C
         -6f, // 8: SD 8 Elite CPU
        -12f, // 9: Battery
    };

    private PartsController mController;
    private HardwarePropertiesManager mHardware;
    private SharedPreferences mPrefs;

    private Phone3DView mPhone3D;
    private FrameLayout mHotspotOverlay;
    private LeaderLineView mLeaderLines;
    private final TextView[] mBadges = new TextView[Phone3DView.PART_COUNT];
    private final GradientDrawable[] mBadgeBgs = new GradientDrawable[Phone3DView.PART_COUNT];

    private TextView mStatPerf;
    private TextView mStatFan;
    private TextView mStatPower;
    private TextView mBtnDebian;

    private final Handler mUiHandler = new Handler(Looper.getMainLooper());
    private HandlerThread mThread;
    private Handler mWorker;
    private LinuxBoot.State mLinuxState;

    private int mLastRpm;
    private float mLastCpuTemp;
    private float mLastSkinTemp;
    private float mLastBatTemp;
    private int mLastBatMa;
    private int mLastBatLevel = 80;
    private boolean mLastSeparation;
    private String mLastProfile = PartsController.PERF_BALANCED;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_phone_3d, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mController = PartsController.get(requireContext());
        mHardware = requireContext().getSystemService(HardwarePropertiesManager.class);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(requireContext());

        mPhone3D = view.findViewById(R.id.phone_3d_view);
        mHotspotOverlay = view.findViewById(R.id.hotspot_overlay);
        mStatPerf = view.findViewById(R.id.stat_perf_val);
        mStatFan = view.findViewById(R.id.stat_fan_val);
        mStatPower = view.findViewById(R.id.stat_power_val);
        mBtnDebian = view.findViewById(R.id.btn_dock_debian);

        mPhone3D.setBackgroundColorRgb(requireContext().getColor(R.color.nx_surface_card));

        buildHotspotBadges();

        mPhone3D.setOnPartTapListener(partId -> mUiHandler.post(() -> handlePartTap(partId)));
        mPhone3D.setOnHotspotsProjectedListener((sx, sy, vis) ->
                mUiHandler.post(() -> updateBadgePositions(sx, sy, vis)));

        // Telemetry strip taps
        view.findViewById(R.id.chip_stat_perf).setOnClickListener(v -> showPerformanceDialog());
        view.findViewById(R.id.chip_stat_fan).setOnClickListener(v -> showFanDialog());
        view.findViewById(R.id.chip_stat_power).setOnClickListener(v -> showChargingDialog());

        // Camera angle presets
        view.findViewById(R.id.btn_cam_back).setOnClickListener(v ->
                mPhone3D.setCameraPreset(22f, 8f));
        view.findViewById(R.id.btn_cam_triggers).setOnClickListener(v ->
                mPhone3D.setCameraPreset(68f, 4f));
        view.findViewById(R.id.btn_cam_front).setOnClickListener(v ->
                mPhone3D.setCameraPreset(180f, 6f));
        view.findViewById(R.id.btn_cam_bottom).setOnClickListener(v ->
                mPhone3D.setCameraPreset(12f, -54f));

        // Bottom quick dock
        view.findViewById(R.id.btn_dock_rgb).setOnClickListener(v -> showRgbMasterDialog());
        view.findViewById(R.id.btn_dock_perf).setOnClickListener(v -> showPerformanceDialog());
        mBtnDebian.setOnClickListener(v -> onDebianClick());
        view.findViewById(R.id.btn_dock_classic).setOnClickListener(v -> {
            if (getActivity() instanceof PartsActivity) {
                ((PartsActivity) getActivity()).switchToClassicView();
            }
        });
    }

    private void buildHotspotBadges() {
        mHotspotOverlay.removeAllViews();

        // Anti-aliased leader lines + anchor dots drawn behind the floating pills
        mLeaderLines = new LeaderLineView(requireContext());
        mHotspotOverlay.addView(mLeaderLines, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int bgCol = requireContext().getColor(R.color.nx_surface_tile);
        int txtCol = requireContext().getColor(R.color.nx_text_primary);
        int strokeCol = requireContext().getColor(R.color.nx_accent);

        for (int i = 0; i < Phone3DView.PART_COUNT; i++) {
            final int partId = i;
            boolean isRichCard = (i == Phone3DView.PART_CPU || i == Phone3DView.PART_BATTERY);

            TextView tv = new TextView(requireContext());
            tv.setText(HOTSPOT_LABELS[i]);
            tv.setTextSize(isRichCard ? 10.5f : 10.5f);
            tv.setTextColor(txtCol);
            tv.setPadding(dp(isRichCard ? 9 : 8), dp(isRichCard ? 5 : 3),
                    dp(isRichCard ? 9 : 8), dp(isRichCard ? 5 : 3));
            tv.setGravity(isRichCard ? Gravity.START : Gravity.CENTER);
            tv.setLineSpacing(dp(1), 1.0f);

            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(isRichCard ? 11 : 12));
            gd.setColor((bgCol & 0x00FFFFFF) | (isRichCard ? 0xE8000000 : 0xD6000000));
            gd.setStroke(dp(1), (strokeCol & 0x00FFFFFF) | 0x88000000);
            tv.setBackground(gd);
            tv.setElevation(dp(2));
            tv.setOnClickListener(v -> {
                mPhone3D.pulsePart(partId);
                handlePartTap(partId);
            });
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mHotspotOverlay.addView(tv, lp);
            mBadges[i] = tv;
            mBadgeBgs[i] = gd;
        }
    }

    private void updateBadgePositions(float[] sx, float[] sy, float[] vis) {
        if (!isAdded()) return;
        float d = getResources().getDisplayMetrics().density;
        int w = mHotspotOverlay.getWidth();
        int h = mHotspotOverlay.getHeight();
        if (w <= 0 || h <= 0) return;

        RgbController rgb = mController.getRgb();
        float[] bx = new float[Phone3DView.PART_COUNT];
        float[] by = new float[Phone3DView.PART_COUNT];
        int[] lineColors = new int[Phone3DView.PART_COUNT];
        int defaultAccent = requireContext().getColor(R.color.nx_accent);

        for (int i = 0; i < Phone3DView.PART_COUNT; i++) {
            TextView tv = mBadges[i];
            if (tv == null) continue;
            float v = vis[i];
            if (v < 0.14f) {
                tv.setVisibility(View.INVISIBLE);
                continue;
            }
            tv.setVisibility(View.VISIBLE);
            tv.setAlpha(Math.min(1f, v));

            int bw = tv.getWidth();
            int bh = tv.getHeight();
            float tx = sx[i] + BADGE_OFFSET_DP_X[i] * d - bw * 0.5f;
            float ty = sy[i] + BADGE_OFFSET_DP_Y[i] * d - bh * 0.5f;
            tx = Math.max(dp(4), Math.min(w - bw - dp(4), tx));
            ty = Math.max(dp(34), Math.min(h - bh - dp(4), ty));
            tv.setTranslationX(tx);
            tv.setTranslationY(ty);

            // Leader line connects the 3D anchor (sx[i], sy[i]) to the nearest side of the pill
            float pillMidY = ty + bh * 0.5f;
            float pillEdgeX = (tx + bw * 0.5f >= sx[i]) ? tx : (tx + bw);
            bx[i] = pillEdgeX;
            by[i] = pillMidY;

            if (i <= Phone3DView.PART_BL2) {
                int liveC = rgb.getLiveZoneColor(i);
                int border = liveC != 0 ? (0xFF000000 | liveC)
                        : ((defaultAccent & 0x00FFFFFF) | 0x66000000);
                mBadgeBgs[i].setStroke(dp(liveC != 0 ? 2 : 1), border);
                lineColors[i] = liveC != 0 ? (0xAA000000 | liveC)
                        : ((defaultAccent & 0x00FFFFFF) | 0x66000000);
            } else if (i == Phone3DView.PART_CPU || i == Phone3DView.PART_BATTERY) {
                int col = (i == Phone3DView.PART_BATTERY && mLastSeparation)
                        ? 0xFF00E5FF
                        : defaultAccent;
                mBadgeBgs[i].setStroke(dp(1), (col & 0x00FFFFFF) | 0xAA000000);
                lineColors[i] = (col & 0x00FFFFFF) | 0xBB000000;
            } else {
                lineColors[i] = (defaultAccent & 0x00FFFFFF) | 0x55000000;
            }
        }
        mLeaderLines.update(sx, sy, bx, by, vis, lineColors);
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.app_name);
        mPhone3D.onResume();
        mThread = new HandlerThread("Nubia3DUi");
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mWorker.post(mTelemetryTask);
        mWorker.post(this::refreshLinux);
        mUiHandler.post(mLedSyncTask);
    }

    @Override
    public void onPause() {
        super.onPause();
        mUiHandler.removeCallbacks(mLedSyncTask);
        mPhone3D.onPause();
        if (mThread != null) {
            mThread.quitSafely();
        }
    }

    private final Runnable mLedSyncTask = new Runnable() {
        @Override
        public void run() {
            if (!isAdded()) return;
            RgbController rgb = mController.getRgb();
            int[] leds = new int[9];
            for (int i = 0; i < 9; i++) {
                leds[i] = rgb.getLiveLedColor(i);
            }
            mPhone3D.updateLiveState(
                    leds,
                    mController.getFanLevel(),
                    mController.isSliderOn(),
                    mController.isCharging(),
                    mController.isSeparationActive(),
                    mLastBatLevel,
                    mController.getProfile());
            mUiHandler.postDelayed(this, LED_SYNC_MS);
        }
    };

    private final Runnable mTelemetryTask = new Runnable() {
        @Override
        public void run() {
            final int level = mController.getFanLevel();
            final int rpm = level > 0 ? mController.readRpm() : 0;
            final float cpu = readCpuTemp();
            final float skin = readSkinTemp();
            final float batTemp = mController.getBatteryTemp() / 10f;
            final int batLevel = mController.getBatteryLevel();
            final boolean sep = mController.isSeparationActive();
            final int batMa = mController.getBatteryCurrentMa();
            final String profile = mController.getProfile();

            mLastRpm = rpm;
            mLastCpuTemp = cpu;
            mLastSkinTemp = skin;
            mLastBatTemp = batTemp;
            mLastBatLevel = batLevel;
            mLastBatMa = batMa;
            mLastSeparation = sep;
            mLastProfile = profile;

            Activity act = getActivity();
            if (act != null) {
                act.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    String perfShort = shortPerfName(profile);
                    mStatPerf.setText(String.format(Locale.US, "%.1f° / %.1f°",
                            cpu > 0 ? cpu : skin, batTemp));
                    mStatFan.setText(level > 0
                            ? String.format(Locale.US, "L%d · %d", level, rpm)
                            : getString(R.string.dash_off));
                    mStatPower.setText(sep
                            ? getString(R.string.dash_charging_bypass)
                            : String.format(Locale.US, "%d%% · %d mA", batLevel, batMa));

                    // Update live Snapdragon 8 Elite CPU & Battery callout bubbles
                    TextView cpuBadge = mBadges[Phone3DView.PART_CPU];
                    if (cpuBadge != null) {
                        cpuBadge.setText(String.format(Locale.US,
                                "SD 8 Elite\n%.1f°C · %s",
                                cpu > 0 ? cpu : skin, perfShort));
                    }
                    TextView batBadge = mBadges[Phone3DView.PART_BATTERY];
                    if (batBadge != null) {
                        String sepMode = sep ? "Bypass" : (batMa + " mA");
                        batBadge.setText(String.format(Locale.US,
                                "Battery · %d%%\n%.1f°C · %s",
                                batLevel, batTemp, sepMode));
                    }
                });
            }
            if (mWorker != null) {
                mWorker.postDelayed(this, TELEMETRY_MS);
            }
        }
    };

    private void refreshLinux() {
        final LinuxBoot.State st = LinuxBoot.check();
        mLinuxState = st;
        Activity act = getActivity();
        if (act != null) {
            act.runOnUiThread(() -> {
                if (!isAdded()) return;
                mBtnDebian.setTextColor(requireContext().getColor(
                        st.ready() ? R.color.nx_accent : R.color.nx_text_secondary));
            });
        }
    }

    private void handlePartTap(int partId) {
        switch (partId) {
            case Phone3DView.PART_FL:
                showFanDialog();
                break;
            case Phone3DView.PART_LL:
                showTriggerDialog(RgbController.ZONE_LL, "Left Trigger");
                break;
            case Phone3DView.PART_RL:
                showTriggerDialog(RgbController.ZONE_RL, "Right Trigger");
                break;
            case Phone3DView.PART_BL1:
                showBackZoneDialog(RgbController.ZONE_BL1, "X Logo Light");
                break;
            case Phone3DView.PART_BL2:
                showBackZoneDialog(RgbController.ZONE_BL2, "Back Logo Light");
                break;
            case Phone3DView.PART_SLIDER:
                showSliderDialog();
                break;
            case Phone3DView.PART_DISPLAY:
                showDisplayDialog();
                break;
            case Phone3DView.PART_USBC:
            case Phone3DView.PART_BATTERY:
                showChargingDialog();
                break;
            case Phone3DView.PART_CPU:
            default:
                showPerformanceDialog();
                break;
        }
    }

    // -------------------------------------------------------------------------
    // Component Control Dialogs
    // -------------------------------------------------------------------------

    private void showFanDialog() {
        LinearLayout root = dialogContainer();
        TextView status = addSubtitle(root, mController.getFanLevel() > 0
                ? getString(R.string.fan_status_on, mController.getFanLevel(), mLastRpm)
                : getString(R.string.fan_status_off));

        Switch swOn = addSwitch(root, getString(R.string.fan_manual_title),
                mPrefs.getBoolean(PartsController.KEY_FAN_MANUAL, false));
        swOn.setOnCheckedChangeListener((b, on) -> {
            mPrefs.edit().putBoolean(PartsController.KEY_FAN_MANUAL, on).apply();
            status.setText(on ? "Turning fan on…" : getString(R.string.fan_status_off));
        });

        int curLv = mPrefs.getInt(PartsController.KEY_FAN_LEVEL, 3);
        TextView lvLabel = addLabel(root, getString(R.string.fan_level_title) + ": " + curLv + " / 5");
        SeekBar sb = new SeekBar(requireContext());
        sb.setMin(1);
        sb.setMax(5);
        sb.setProgress(curLv);
        sb.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (!fromUser) return;
                lvLabel.setText(getString(R.string.fan_level_title) + ": " + p + " / 5");
                mPrefs.edit().putInt(PartsController.KEY_FAN_LEVEL, p).apply();
            }
        });
        root.addView(sb);

        Switch swGames = addSwitch(root, getString(R.string.fan_games_title),
                mPrefs.getBoolean(PartsController.KEY_FAN_GAMES, true));
        swGames.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit().putBoolean(PartsController.KEY_FAN_GAMES, on).apply());

        Switch swCharge = addSwitch(root, getString(R.string.fan_charging_title),
                mPrefs.getBoolean(PartsController.KEY_FAN_CHARGING, true));
        swCharge.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit().putBoolean(PartsController.KEY_FAN_CHARGING, on).apply());

        addDivider(root);
        addLabel(root, "Cooling Fan RGB Ring");
        addZoneRgbEditor(root, RgbController.ZONE_FL);

        new AlertDialog.Builder(requireContext())
                .setTitle("Cooling Fan & RGB")
                .setView(wrapScroll(root))
                .setNeutralButton("All RGB…", (d, w) -> openFragment(new RgbFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showTriggerDialog(int zoneIdx, String title) {
        LinearLayout root = dialogContainer();

        addLabel(root, getString(R.string.trigger_mode_title));
        String[] modeVals = getResources().getStringArray(R.array.trigger_mode_values);
        String[] modeNames = getResources().getStringArray(R.array.trigger_mode_entries);
        addRadioSelector(root, modeNames, modeVals,
                mPrefs.getString(TriggerController.KEY_MODE, "off"),
                v -> mPrefs.edit().putString(TriggerController.KEY_MODE, v).apply());

        addLabel(root, getString(R.string.trigger_action_title));
        String[] actVals = getResources().getStringArray(R.array.trigger_action_values);
        String[] actNames = getResources().getStringArray(R.array.trigger_action_entries);
        addRadioSelector(root, actNames, actVals,
                mPrefs.getString(TriggerController.KEY_ACTION, "touch"),
                v -> mPrefs.edit().putString(TriggerController.KEY_ACTION, v).apply());

        addLabel(root, getString(R.string.trigger_sensitivity_title));
        String[] sensVals = getResources().getStringArray(R.array.trigger_sensitivity_values);
        String[] sensNames = getResources().getStringArray(R.array.trigger_sensitivity_entries);
        addRadioSelector(root, sensNames, sensVals,
                mPrefs.getString(TriggerController.KEY_SENSITIVITY, "2"),
                v -> mPrefs.edit().putString(TriggerController.KEY_SENSITIVITY, v).apply());

        Switch swSwap = addSwitch(root, getString(R.string.trigger_swap_title),
                mPrefs.getBoolean(TriggerController.KEY_SWAP, false));
        swSwap.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit().putBoolean(TriggerController.KEY_SWAP, on).apply());

        LinearLayout btnRow = new LinearLayout(requireContext());
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button btnPos = new Button(requireContext());
        btnPos.setText("Position L / R");
        btnPos.setOnClickListener(v ->
                TriggerOverlay.show(requireContext(), mController.getTriggers()));
        Button btnCal = new Button(requireContext());
        btnCal.setText("Calibrate");
        btnCal.setOnClickListener(v -> {
            Activity act = requireActivity();
            mWorker.post(() -> {
                boolean ok = mController.getTriggers().calibrate();
                act.runOnUiThread(() -> Toast.makeText(act,
                        ok ? R.string.trigger_calibrate_ok : R.string.trigger_calibrate_fail,
                        Toast.LENGTH_SHORT).show());
            });
        });
        btnRow.addView(btnPos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btnRow.addView(btnCal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(btnRow);

        addDivider(root);
        addLabel(root, title + " RGB Light");
        addZoneRgbEditor(root, zoneIdx);

        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setView(wrapScroll(root))
                .setNeutralButton("All RGB…", (d, w) -> openFragment(new RgbFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showBackZoneDialog(int zoneIdx, String title) {
        LinearLayout root = dialogContainer();
        addZoneRgbEditor(root, zoneIdx);
        addDivider(root);
        addGlobalRgbQuickControls(root);

        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setView(wrapScroll(root))
                .setNeutralButton("All RGB…", (d, w) -> openFragment(new RgbFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showRgbMasterDialog() {
        LinearLayout root = dialogContainer();
        addGlobalRgbQuickControls(root);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nav_rgb_title)
                .setView(wrapScroll(root))
                .setNeutralButton("Full RGB Settings…", (d, w) -> openFragment(new RgbFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showSliderDialog() {
        LinearLayout root = dialogContainer();
        addSubtitle(root, mController.isSliderOn()
                ? getString(R.string.slider_state_on)
                : getString(R.string.slider_state_off));

        String[] vals = getResources().getStringArray(R.array.slider_action_values);
        String[] names = getResources().getStringArray(R.array.slider_action_entries);
        addRadioSelector(root, names, vals,
                mPrefs.getString(PartsController.KEY_SLIDER_ACTION, PartsController.SLIDER_FAN),
                v -> mPrefs.edit().putString(PartsController.KEY_SLIDER_ACTION, v).apply());

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.slider_category)
                .setView(wrapScroll(root))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showDisplayDialog() {
        LinearLayout root = dialogContainer();
        Switch swTap = addSwitch(root, getString(R.string.aod_tap_title),
                mPrefs.getBoolean(AmbientController.KEY_TAP, false));
        swTap.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit().putBoolean(AmbientController.KEY_TAP, on).apply());

        if (AmbientController.get(requireContext()).hasPickupSensor()) {
            Switch swLift = addSwitch(root, getString(R.string.aod_lift_title),
                    mPrefs.getBoolean(AmbientController.KEY_LIFT, false));
            swLift.setOnCheckedChangeListener((b, on) ->
                    mPrefs.edit().putBoolean(AmbientController.KEY_LIFT, on).apply());
        }

        Switch swSched = addSwitch(root, getString(R.string.aod_schedule_title),
                mPrefs.getBoolean(AmbientController.KEY_SCHEDULE, false));
        swSched.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit().putBoolean(AmbientController.KEY_SCHEDULE, on).apply());

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.ambient_category)
                .setView(wrapScroll(root))
                .setNeutralButton("Schedule Times…", (d, w) -> openFragment(new AmbientFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showChargingDialog() {
        LinearLayout root = dialogContainer();
        String st = String.format(Locale.US,
                "Charge: %d%% · Battery: %.1f °C · %d mA\n%s",
                mLastBatLevel, mLastBatTemp, mLastBatMa,
                mController.isSeparationActive()
                        ? getString(R.string.charge_status_active)
                        : getString(R.string.charge_status_inactive));
        addSubtitle(root, st);

        addLabel(root, getString(R.string.charge_separation_title));
        String[] vals = getResources().getStringArray(R.array.charge_separation_values);
        String[] names = getResources().getStringArray(R.array.charge_separation_entries);
        addRadioSelector(root, names, vals,
                mPrefs.getString(PartsController.KEY_CHARGE_SEPARATION, PartsController.SEPARATION_OFF),
                v -> mPrefs.edit().putString(PartsController.KEY_CHARGE_SEPARATION, v).apply());

        new AlertDialog.Builder(requireContext())
                .setTitle("Battery & Charge Separation")
                .setView(wrapScroll(root))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showPerformanceDialog() {
        LinearLayout root = dialogContainer();
        addSubtitle(root, String.format(Locale.US,
                "CPU %.1f °C · Battery %.1f °C · Skin %.1f °C",
                mLastCpuTemp > 0 ? mLastCpuTemp : mLastSkinTemp,
                mLastBatTemp, mLastSkinTemp));

        String[] vals = getResources().getStringArray(R.array.perf_mode_values);
        String[] names = getResources().getStringArray(R.array.perf_mode_entries);
        addRadioSelector(root, names, vals,
                mPrefs.getString(PartsController.KEY_PERF_MODE, PartsController.PERF_BALANCED),
                v -> mPrefs.edit().putString(PartsController.KEY_PERF_MODE, v).apply());

        new AlertDialog.Builder(requireContext())
                .setTitle("Snapdragon 8 Elite · Performance")
                .setView(wrapScroll(root))
                .setNeutralButton("Cooling & Slider…", (d, w) -> openFragment(new PerfCoolingFragment()))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void onDebianClick() {
        LinuxBoot.State st = mLinuxState;
        if (st == null || !st.ready()) {
            int msg = (st != null && LinuxBoot.NOHOOK.equals(st.status))
                    ? R.string.linux_nohook
                    : R.string.linux_missing;
            Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.linux_confirm_title)
                .setMessage(R.string.linux_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.linux_confirm_ok, (d, w) -> {
                    Activity act = requireActivity();
                    mWorker.post(() -> {
                        if (!LinuxBoot.restartIntoDebian(act)) {
                            act.runOnUiThread(() -> Toast.makeText(act,
                                    R.string.linux_failed, Toast.LENGTH_LONG).show());
                        }
                    });
                })
                .show();
    }

    // -------------------------------------------------------------------------
    // Inline Per-Zone RGB Editor & Global RGB Controls
    // -------------------------------------------------------------------------

    private void addZoneRgbEditor(LinearLayout root, int zoneIdx) {
        final String keyOn = RgbController.KEY_ZONE_ON[zoneIdx];
        final String keyCol = RgbController.KEY_ZONE_COLOR[zoneIdx];
        final int initial = mPrefs.getInt(keyCol, RgbController.DEFAULT_ZONE_COLOR[zoneIdx]) & 0xFFFFFF;
        final int[] rgb = {Color.red(initial), Color.green(initial), Color.blue(initial)};

        Switch swZone = addSwitch(root, "Zone light on (Per-zone custom mode)",
                mPrefs.getBoolean(keyOn, true));
        swZone.setOnCheckedChangeListener((b, on) ->
                mPrefs.edit()
                        .putBoolean(keyOn, on)
                        .putString(RgbController.KEY_CUSTOM_MODE, "per_zone")
                        .apply());

        TextView swatch = new TextView(requireContext());
        swatch.setGravity(Gravity.CENTER);
        swatch.setTextSize(13);
        swatch.setHeight(dp(40));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        swatch.setBackground(bg);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(6);
        root.addView(swatch, swLp);

        SeekBar sbR = addRgbSlider(root, "R", rgb[0], 0xFFFF5252);
        SeekBar sbG = addRgbSlider(root, "G", rgb[1], 0xFF69F0AE);
        SeekBar sbB = addRgbSlider(root, "B", rgb[2], 0xFF448AFF);

        Runnable applyColor = () -> {
            int col = ((rgb[0] & 0xFF) << 16) | ((rgb[1] & 0xFF) << 8) | (rgb[2] & 0xFF);
            bg.setColor(0xFF000000 | col);
            swatch.setText(String.format(Locale.US, "#%06X", col));
            double lum = 0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2];
            swatch.setTextColor(lum > 140 ? Color.BLACK : Color.WHITE);
        };
        applyColor.run();

        Runnable commitColor = () -> {
            int col = ((rgb[0] & 0xFF) << 16) | ((rgb[1] & 0xFF) << 8) | (rgb[2] & 0xFF);
            swZone.setChecked(true);
            mPrefs.edit()
                    .putBoolean(keyOn, true)
                    .putInt(keyCol, col)
                    .putString(RgbController.KEY_CUSTOM_MODE, "per_zone")
                    .apply();
        };

        SeekBar.OnSeekBarChangeListener l = new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (!fromUser) return;
                if (seekBar == sbR) rgb[0] = p;
                else if (seekBar == sbG) rgb[1] = p;
                else if (seekBar == sbB) rgb[2] = p;
                applyColor.run();
                commitColor.run();
            }
        };
        sbR.setOnSeekBarChangeListener(l);
        sbG.setOnSeekBarChangeListener(l);
        sbB.setOnSeekBarChangeListener(l);

        LinearLayout chips = new LinearLayout(requireContext());
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        root.addView(chips, clp);

        int sz = dp(26);
        for (int qc : QUICK_COLORS) {
            Button b = new Button(requireContext());
            GradientDrawable cd = new GradientDrawable();
            cd.setShape(GradientDrawable.OVAL);
            cd.setColor(0xFF000000 | qc);
            cd.setStroke(dp(1), 0x55FFFFFF);
            b.setBackground(cd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.setMargins(dp(3), 0, dp(3), 0);
            b.setOnClickListener(v -> {
                rgb[0] = Color.red(qc);
                rgb[1] = Color.green(qc);
                rgb[2] = Color.blue(qc);
                sbR.setProgress(rgb[0]);
                sbG.setProgress(rgb[1]);
                sbB.setProgress(rgb[2]);
                applyColor.run();
                commitColor.run();
            });
            chips.addView(b, lp);
        }
    }

    private void addGlobalRgbQuickControls(LinearLayout root) {
        addLabel(root, getString(R.string.rgb_custom_mode_title));
        String[] vals = getResources().getStringArray(R.array.rgb_custom_mode_values);
        String[] names = getResources().getStringArray(R.array.rgb_custom_mode_entries);
        addRadioSelector(root, names, vals,
                mPrefs.getString(RgbController.KEY_CUSTOM_MODE, "off"),
                v -> mPrefs.edit().putString(RgbController.KEY_CUSTOM_MODE, v).apply());

        int br = mPrefs.getInt(RgbController.KEY_BRIGHTNESS, 9);
        TextView brLbl = addLabel(root, getString(R.string.rgb_brightness_title) + ": " + br + " / 12");
        SeekBar sbBr = new SeekBar(requireContext());
        sbBr.setMax(12);
        sbBr.setProgress(br);
        sbBr.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (!fromUser) return;
                brLbl.setText(getString(R.string.rgb_brightness_title) + ": " + p + " / 12");
                mPrefs.edit().putInt(RgbController.KEY_BRIGHTNESS, p).apply();
            }
        });
        root.addView(sbBr);

        int sp = mPrefs.getInt(RgbController.KEY_CUSTOM_SPEED, 5);
        TextView spLbl = addLabel(root, getString(R.string.rgb_custom_speed_title) + ": " + sp + " / 10");
        SeekBar sbSp = new SeekBar(requireContext());
        sbSp.setMin(1);
        sbSp.setMax(10);
        sbSp.setProgress(sp);
        sbSp.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (!fromUser) return;
                spLbl.setText(getString(R.string.rgb_custom_speed_title) + ": " + p + " / 10");
                mPrefs.edit().putInt(RgbController.KEY_CUSTOM_SPEED, p).apply();
            }
        });
        root.addView(sbSp);
    }

    // -------------------------------------------------------------------------
    // Anti-aliased Leader Line & Anchor Dot Overlay
    // -------------------------------------------------------------------------

    private static final class LeaderLineView extends View {
        private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] mAx = new float[Phone3DView.PART_COUNT];
        private final float[] mAy = new float[Phone3DView.PART_COUNT];
        private final float[] mBx = new float[Phone3DView.PART_COUNT];
        private final float[] mBy = new float[Phone3DView.PART_COUNT];
        private final float[] mVis = new float[Phone3DView.PART_COUNT];
        private final int[] mCols = new int[Phone3DView.PART_COUNT];
        private final float mDensity;

        LeaderLineView(Context context) {
            super(context);
            mDensity = context.getResources().getDisplayMetrics().density;
            mLinePaint.setStyle(Paint.Style.STROKE);
            mLinePaint.setStrokeWidth(1.3f * mDensity);
            mLinePaint.setStrokeCap(Paint.Cap.ROUND);
            mDotPaint.setStyle(Paint.Style.FILL);
        }

        void update(float[] ax, float[] ay, float[] bx, float[] by, float[] vis, int[] cols) {
            System.arraycopy(ax, 0, mAx, 0, Phone3DView.PART_COUNT);
            System.arraycopy(ay, 0, mAy, 0, Phone3DView.PART_COUNT);
            System.arraycopy(bx, 0, mBx, 0, Phone3DView.PART_COUNT);
            System.arraycopy(by, 0, mBy, 0, Phone3DView.PART_COUNT);
            System.arraycopy(vis, 0, mVis, 0, Phone3DView.PART_COUNT);
            System.arraycopy(cols, 0, mCols, 0, Phone3DView.PART_COUNT);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            for (int i = 0; i < Phone3DView.PART_COUNT; i++) {
                if (i == Phone3DView.PART_DISPLAY || i == Phone3DView.PART_USBC) continue;
                float v = mVis[i];
                if (v < 0.14f) continue;
                int baseCol = mCols[i];
                int alpha = Math.round(Color.alpha(baseCol) * Math.min(1f, v));
                mLinePaint.setColor((baseCol & 0x00FFFFFF) | (alpha << 24));
                mDotPaint.setColor((baseCol & 0x00FFFFFF) | (Math.min(255, alpha + 50) << 24));

                // Draw clean crisp bent or direct leader line from 3D anchor dot to badge edge
                float ax = mAx[i], ay = mAy[i], bx = mBx[i], by = mBy[i];
                canvas.drawLine(ax, ay, bx, by, mLinePaint);
                canvas.drawCircle(ax, ay, 3.0f * mDensity, mDotPaint);
            }
        }
    }

    // -------------------------------------------------------------------------
    // UI & Thermal Helpers
    // -------------------------------------------------------------------------

    private void openFragment(Fragment fragment) {
        if (getActivity() instanceof PartsActivity) {
            ((PartsActivity) getActivity()).openSubFragment(fragment);
        }
    }

    private LinearLayout dialogContainer() {
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(12), dp(20), dp(8));
        return root;
    }

    private ScrollView wrapScroll(View child) {
        ScrollView sv = new ScrollView(requireContext());
        sv.addView(child);
        return sv;
    }

    private TextView addSubtitle(LinearLayout parent, String text) {
        TextView tv = new TextView(requireContext());
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(requireContext().getColor(R.color.nx_text_secondary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(tv, lp);
        return tv;
    }

    private TextView addLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(requireContext());
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(requireContext().getColor(R.color.nx_accent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(4);
        parent.addView(tv, lp);
        return tv;
    }

    private Switch addSwitch(LinearLayout parent, String label, boolean checked) {
        Switch sw = new Switch(requireContext());
        sw.setText(label);
        sw.setChecked(checked);
        sw.setPadding(0, dp(6), 0, dp(6));
        parent.addView(sw);
        return sw;
    }

    private void addDivider(LinearLayout parent) {
        View v = new View(requireContext());
        v.setBackgroundColor(0x28888888);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(6);
        parent.addView(v, lp);
    }

    private SeekBar addRgbSlider(LinearLayout parent, String label, int val, int tint) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);

        TextView tv = new TextView(requireContext());
        tv.setText(label);
        tv.setTextColor(tint);
        tv.setWidth(dp(22));
        row.addView(tv);

        SeekBar sb = new SeekBar(requireContext());
        sb.setMax(255);
        sb.setProgress(val);
        row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(row, lp);
        return sb;
    }

    private interface StringConsumer {
        void accept(String value);
    }

    private void addRadioSelector(LinearLayout parent, String[] labels, String[] values,
            String current, StringConsumer onSelect) {
        RadioGroup rg = new RadioGroup(requireContext());
        rg.setOrientation(RadioGroup.VERTICAL);
        for (int i = 0; i < labels.length && i < values.length; i++) {
            RadioButton rb = new RadioButton(requireContext());
            rb.setId(View.generateViewId());
            rb.setText(labels[i]);
            rb.setTag(values[i]);
            rg.addView(rb);
            if (values[i].equals(current)) {
                rg.check(rb.getId());
            }
        }
        rg.setOnCheckedChangeListener((group, checkedId) -> {
            RadioButton rb = group.findViewById(checkedId);
            if (rb != null && rb.getTag() instanceof String) {
                onSelect.accept((String) rb.getTag());
            }
        });
        parent.addView(rg);
    }

    private float readCpuTemp() {
        try {
            float[] temps = mHardware.getDeviceTemperatures(
                    HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU,
                    HardwarePropertiesManager.TEMPERATURE_CURRENT);
            float max = 0;
            for (float t : temps) {
                if (t > 0 && t < 150) max = Math.max(max, t);
            }
            return max;
        } catch (Exception e) {
            return 0;
        }
    }

    private float readSkinTemp() {
        try {
            float[] temps = mHardware.getDeviceTemperatures(
                    HardwarePropertiesManager.DEVICE_TEMPERATURE_SKIN,
                    HardwarePropertiesManager.TEMPERATURE_CURRENT);
            float max = 0;
            for (float t : temps) {
                if (t > 0 && t < 150) max = Math.max(max, t);
            }
            return max;
        } catch (Exception e) {
            return 0;
        }
    }

    private String shortPerfName(String profile) {
        switch (profile) {
            case PartsController.PERF_ULTRA:   return getString(R.string.perf_mode_short_ultra);
            case PartsController.PERF_EXTREME: return getString(R.string.perf_mode_short_extreme);
            case "performance":                return getString(R.string.perf_mode_short_performance);
            default:                           return getString(R.string.perf_mode_short_balanced);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }
}
