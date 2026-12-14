/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.SystemProperties;

import java.util.Locale;

/**
 * Drives the Awinic aw22xxx_led MCU (/sys/class/leds/aw22xxx_led) for:
 *  1) Stock firmware animations across 3 independent zones (back, shoulder, fan),
 *  2) Direct 27-channel AW22127 PWM custom RGB, per-zone 5-zone custom RGB
 *     (LL, RL, FL, BL1, BL2), and gamma-corrected smooth rainbow animations,
 *  3) Hardware imax brightness and smart event-driven lighting.
 */
public class RgbController {
    static final int ZONE_LL = 0;
    static final int ZONE_RL = 1;
    static final int ZONE_FL = 2;
    static final int ZONE_BL1 = 3;
    static final int ZONE_BL2 = 4;

    static final String KEY_BRIGHTNESS = "rgb_brightness";
    static final String KEY_CUSTOM_MODE = "rgb_custom_mode";
    static final String KEY_CUSTOM_COLOR = "rgb_custom_color";
    static final String KEY_CUSTOM_SPEED = "rgb_custom_speed";
    static final int DEFAULT_CUSTOM_COLOR = 0x00E5FF;

    static final String[] KEY_ZONE_COLOR = {
        "rgb_zone_ll_color",
        "rgb_zone_rl_color",
        "rgb_zone_fl_color",
        "rgb_zone_bl1_color",
        "rgb_zone_bl2_color",
    };
    static final String[] KEY_ZONE_ON = {
        "rgb_zone_ll_on",
        "rgb_zone_rl_on",
        "rgb_zone_fl_on",
        "rgb_zone_bl1_on",
        "rgb_zone_bl2_on",
    };
    static final int[] DEFAULT_ZONE_COLOR = {
        0xFF1744, // LL (Red)
        0x2979FF, // RL (Blue)
        0x00E5FF, // FL (Cyan)
        0xFF1744, // BL1 "X" (Red)
        0xAA00FF, // BL2 Logo (Purple)
    };

    static final String KEY_BACK_MODE = "rgb_back_mode";
    static final String KEY_BACK_COLOR = "rgb_back_color";
    static final String KEY_SHOULDER_MODE = "rgb_shoulder_mode";
    static final String KEY_SHOULDER_COLOR = "rgb_shoulder_color";
    static final String KEY_SHOULDER_SYNC = "rgb_shoulder_sync";
    static final String KEY_FAN_MODE = "rgb_fan_mode";
    static final String KEY_FAN_COLOR = "rgb_fan_color";
    static final String KEY_FAN_SYNC = "rgb_fan_sync";

    static final String KEY_NOTIF_PULSE = "rgb_notif_pulse";
    static final String KEY_NOTIF_COLOR = "rgb_notif_color";
    static final String KEY_CHARGE_GLOW = "rgb_charge_glow";
    static final String KEY_CHARGE_COLOR = "rgb_charge_color";
    static final String KEY_PERF_SYNC = "rgb_perf_sync";
    static final String KEY_GAME_BOOST = "rgb_game_boost";

    private static final String PROP_LED_BACK = "sys.nubia.led_back";
    private static final String PROP_LED_SHOULDER = "sys.nubia.led_shoulder";
    private static final String PROP_LED_FAN = "sys.nubia.led_fan";
    private static final String PROP_LED_IMAX = "sys.nubia.led_imax";

    private static final String PROP_PWM_INIT = "sys.nubia.led_pwm_init";
    private static final String PROP_PWM_SL = "sys.nubia.led_pwm_sl";
    private static final String PROP_PWM_ALL = "sys.nubia.led_pwm_all";
    private static final String PROP_PWM_WAVE = "sys.nubia.led_pwm_wave";

    private static final int OFF_BACK = 0x000;
    private static final int ON_FAN_DEFAULT = 0x001;
    private static final int OFF_FAN = 0x002;
    private static final int OFF_SHOULDER = 0x003;

    private static final long FRAME_MS = 75L;
    private static final long WAVE_FRAME_MS = 110L;

    // Physical spatial hue offsets (degrees) for the 9 AW22127 RGB channels:
    // 0=LL (top-left), 1=RL (bottom-left), 2..5=FL0..3 (fan ring swirl),
    // 6=BL1 ("X" top-right), 7=BL2 (logo bottom-left), 8=aux
    private static final float[] LED_WAVE_OFFSET = {
        0f, 155f, 45f, 70f, 95f, 120f, 20f, 145f, 165f
    };

    // Perceptual gamma 2.2 LUT so linear PWM LEDs show deep, vivid hues instead of pastels.
    private static final int[] GAMMA_LUT = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            double norm = i / 255.0;
            int out = (int) Math.round(Math.pow(norm, 2.2) * 255.0);
            if (i > 0 && out == 0) out = 1;
            GAMMA_LUT[i] = out;
        }
    }

    private final SharedPreferences mPrefs;
    private final Handler mHandler;

    private int mLastImax = -1;
    private int mLastBack = -1;
    private int mLastShoulder = -1;
    private int mLastFan = -1;

    private boolean mCustomRunning;
    private boolean mPwmReady;
    private String mActiveCustomMode = "off";
    private float mPhase;
    private long mFrameTick;
    private int mLastSolidColor = -1;
    private int mLastZoneHash = -1;

    // Live RGB colors (0xRRGGBB, 0 = off) for the 9 hardware LEDs, read by 3D UI.
    private final int[] mLiveLeds = new int[9];

    RgbController(SharedPreferences prefs, Handler handler) {
        mPrefs = prefs;
        mHandler = handler;
    }

    /** Returns live 0xRRGGBB color (0 if off) for one of the 9 LEDs (0..8). */
    public int getLiveLedColor(int index) {
        if (index < 0 || index >= mLiveLeds.length) return 0;
        return mLiveLeds[index];
    }

    /** Returns live 0xRRGGBB color (0 if off) for one of the 5 named zones (ZONE_*). */
    public int getLiveZoneColor(int zone) {
        switch (zone) {
            case ZONE_LL:  return mLiveLeds[0];
            case ZONE_RL:  return mLiveLeds[1];
            case ZONE_FL:  return mLiveLeds[2];
            case ZONE_BL1: return mLiveLeds[6];
            case ZONE_BL2: return mLiveLeds[7];
            default:       return 0;
        }
    }

    void apply(boolean screenOn, boolean triggersActive, boolean fanRunning,
            boolean inGame, boolean sliderOn, boolean charging, boolean fastCharging,
            boolean hasActiveNotif, String profile) {
        int wantImax = Math.max(0, Math.min(12, mPrefs.getInt(KEY_BRIGHTNESS, 9)));
        if (wantImax != mLastImax) {
            mLastImax = wantImax;
            SystemProperties.set(PROP_LED_IMAX, String.format(Locale.US, "%x", wantImax));
        }

        String customMode = screenOn ? mPrefs.getString(KEY_CUSTOM_MODE, "off") : "off";
        if (!"off".equals(customMode)) {
            startCustomMode(customMode);
            return;
        }
        stopCustomMode();

        boolean gamingNow = inGame || sliderOn;
        boolean perfSync = mPrefs.getBoolean(KEY_PERF_SYNC, false);
        boolean gameBoost = mPrefs.getBoolean(KEY_GAME_BOOST, false);

        int wantBack = computeWantBack(
                screenOn, gamingNow, charging, fastCharging, hasActiveNotif,
                profile, perfSync, gameBoost);

        int wantShoulder = computeWantShoulder(
                screenOn, triggersActive, gamingNow, gameBoost);

        int wantFan = computeWantFan(
                screenOn, fanRunning, profile, perfSync);

        // Approximate live colors for the 3D preview when stock firmware presets are active.
        int backPreview = wantBack == OFF_BACK ? 0 : presetPreviewColor(
                parseInt(mPrefs.getString(KEY_BACK_COLOR, "1"), 1, 1, 8));
        int shPreview = wantShoulder == OFF_SHOULDER ? 0 : presetPreviewColor(
                parseInt(mPrefs.getString(KEY_SHOULDER_COLOR, "1"), 1, 1, 8));
        int fanPreview = wantFan == OFF_FAN ? 0 : (wantFan == ON_FAN_DEFAULT
                ? 0x00E5FF
                : presetPreviewColor(1 + (parseInt(mPrefs.getString(KEY_FAN_COLOR, "0"), 0, 0, 15) % 8)));
        mLiveLeds[0] = shPreview;
        mLiveLeds[1] = shPreview;
        mLiveLeds[2] = fanPreview;
        mLiveLeds[3] = fanPreview;
        mLiveLeds[4] = fanPreview;
        mLiveLeds[5] = fanPreview;
        mLiveLeds[6] = backPreview;
        mLiveLeds[7] = backPreview;
        mLiveLeds[8] = backPreview;

        int delay = 0;
        if (wantBack != mLastBack) {
            mLastBack = wantBack;
            scheduleEffect(PROP_LED_BACK, wantBack, delay);
            delay += 80;
        }
        if (wantShoulder != mLastShoulder) {
            mLastShoulder = wantShoulder;
            scheduleEffect(PROP_LED_SHOULDER, wantShoulder, delay);
            delay += 80;
        }
        if (wantFan != mLastFan) {
            mLastFan = wantFan;
            scheduleEffect(PROP_LED_FAN, wantFan, delay);
        }
    }

    private void startCustomMode(String mode) {
        boolean firstStart = !mCustomRunning;
        if (firstStart) {
            mCustomRunning = true;
            mPwmReady = false;
            mLastBack = -1;
            mLastShoulder = -1;
            mLastFan = -1;
            mLastSolidColor = -1;
            mLastZoneHash = -1;
            mHandler.removeCallbacks(mInitPwmTask);
            mHandler.removeCallbacks(mAnimTick);
            SystemProperties.set(PROP_PWM_INIT, "0");
            SystemProperties.set(PROP_PWM_INIT, "1");
            mActiveCustomMode = mode;
            mHandler.postDelayed(mInitPwmTask, 220L);
            return;
        }

        if (!mode.equals(mActiveCustomMode)) {
            mActiveCustomMode = mode;
            mHandler.removeCallbacks(mAnimTick);
            mLastSolidColor = -1;
            mLastZoneHash = -1;
        }

        if (!mPwmReady) {
            return;
        }

        if ("solid".equals(mode)) {
            int color = mPrefs.getInt(KEY_CUSTOM_COLOR, DEFAULT_CUSTOM_COLOR) & 0xFFFFFF;
            if (color != mLastSolidColor) {
                mLastSolidColor = color;
                sendAllColor(Color.red(color), Color.green(color), Color.blue(color));
            }
            return;
        }
        if ("per_zone".equals(mode)) {
            applyPerZoneColors(false);
            return;
        }
        mHandler.removeCallbacks(mAnimTick);
        mHandler.post(mAnimTick);
    }

    private final Runnable mInitPwmTask = new Runnable() {
        @Override
        public void run() {
            if (!mCustomRunning) {
                return;
            }
            SystemProperties.set(PROP_PWM_SL, "0");
            SystemProperties.set(PROP_PWM_SL, "1");
            mPwmReady = true;
            if ("solid".equals(mActiveCustomMode)) {
                int color = mPrefs.getInt(KEY_CUSTOM_COLOR, DEFAULT_CUSTOM_COLOR) & 0xFFFFFF;
                mLastSolidColor = color;
                sendAllColor(Color.red(color), Color.green(color), Color.blue(color));
            } else if ("per_zone".equals(mActiveCustomMode)) {
                applyPerZoneColors(true);
            } else if (!"off".equals(mActiveCustomMode)) {
                mHandler.post(mAnimTick);
            }
        }
    };

    private void stopCustomMode() {
        if (!mCustomRunning) {
            return;
        }
        mCustomRunning = false;
        mPwmReady = false;
        mActiveCustomMode = "off";
        mLastSolidColor = -1;
        mLastZoneHash = -1;
        mHandler.removeCallbacks(mInitPwmTask);
        mHandler.removeCallbacks(mAnimTick);
        sendAllColor(0, 0, 0);
        mLastBack = -1;
        mLastShoulder = -1;
        mLastFan = -1;
    }

    private void applyPerZoneColors(boolean force) {
        int[] zc = new int[5];
        int hash = 17;
        for (int z = 0; z < 5; z++) {
            boolean on = mPrefs.getBoolean(KEY_ZONE_ON[z], true);
            int c = on ? (mPrefs.getInt(KEY_ZONE_COLOR[z], DEFAULT_ZONE_COLOR[z]) & 0xFFFFFF) : 0;
            zc[z] = c;
            hash = hash * 31 + c;
        }
        if (!force && hash == mLastZoneHash) {
            return;
        }
        mLastZoneHash = hash;
        int[] leds = new int[9];
        leds[0] = zc[ZONE_LL];
        leds[1] = zc[ZONE_RL];
        leds[2] = zc[ZONE_FL];
        leds[3] = zc[ZONE_FL];
        leds[4] = zc[ZONE_FL];
        leds[5] = zc[ZONE_FL];
        leds[6] = zc[ZONE_BL1];
        leds[7] = zc[ZONE_BL2];
        leds[8] = zc[ZONE_BL2];
        sendPerLedColors(leds);
    }

    private void sendAllColor(int r, int g, int b) {
        int raw = ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        for (int i = 0; i < 9; i++) {
            mLiveLeds[i] = raw;
        }
        int gr = GAMMA_LUT[r & 0xFF];
        int gg = GAMMA_LUT[g & 0xFF];
        int gb = GAMMA_LUT[b & 0xFF];
        SystemProperties.set("sys.nubia.led_r", String.format(Locale.US, "%02x", gr));
        SystemProperties.set("sys.nubia.led_g", String.format(Locale.US, "%02x", gg));
        SystemProperties.set("sys.nubia.led_b", String.format(Locale.US, "%02x", gb));
        SystemProperties.set(PROP_PWM_ALL, Long.toString(++mFrameTick));
    }

    private void sendPerLedColors(int[] leds) {
        for (int i = 0; i < 9; i++) {
            int c = leds[i] & 0xFFFFFF;
            mLiveLeds[i] = c;
            int gr = GAMMA_LUT[(c >> 16) & 0xFF];
            int gg = GAMMA_LUT[(c >> 8) & 0xFF];
            int gb = GAMMA_LUT[c & 0xFF];
            SystemProperties.set("sys.nubia.led_r" + i, String.format(Locale.US, "%02x", gr));
            SystemProperties.set("sys.nubia.led_g" + i, String.format(Locale.US, "%02x", gg));
            SystemProperties.set("sys.nubia.led_b" + i, String.format(Locale.US, "%02x", gb));
        }
        SystemProperties.set(PROP_PWM_WAVE, Long.toString(++mFrameTick));
    }

    private final Runnable mAnimTick = new Runnable() {
        @Override
        public void run() {
            if (!mCustomRunning || !mPwmReady || "off".equals(mActiveCustomMode)
                    || "solid".equals(mActiveCustomMode) || "per_zone".equals(mActiveCustomMode)) {
                return;
            }
            int speed = Math.max(1, Math.min(10, mPrefs.getInt(KEY_CUSTOM_SPEED, 5)));
            int baseColor = mPrefs.getInt(KEY_CUSTOM_COLOR, DEFAULT_CUSTOM_COLOR) & 0xFFFFFF;
            long delay = FRAME_MS;

            if ("rainbow_cycle".equals(mActiveCustomMode)) {
                mPhase = (mPhase + speed * 1.4f) % 360f;
                int c = Color.HSVToColor(new float[]{mPhase, 1f, 1f});
                sendAllColor(Color.red(c), Color.green(c), Color.blue(c));
            } else if ("rainbow_wave".equals(mActiveCustomMode)) {
                mPhase = (mPhase + speed * 2.0f) % 360f;
                int[] leds = new int[9];
                for (int i = 0; i < 9; i++) {
                    float h = (mPhase + LED_WAVE_OFFSET[i]) % 360f;
                    leds[i] = Color.HSVToColor(new float[]{h, 1f, 1f}) & 0xFFFFFF;
                }
                sendPerLedColors(leds);
                delay = WAVE_FRAME_MS;
            } else if ("breath".equals(mActiveCustomMode)) {
                mPhase = (mPhase + speed * 0.055f) % (float) (Math.PI * 2.0);
                double scale = 0.12 + 0.88 * (0.5 - 0.5 * Math.cos(mPhase));
                int r = (int) Math.round(Color.red(baseColor) * scale);
                int g = (int) Math.round(Color.green(baseColor) * scale);
                int b = (int) Math.round(Color.blue(baseColor) * scale);
                sendAllColor(r, g, b);
            } else if ("neon_fade".equals(mActiveCustomMode)) {
                mPhase = (mPhase + speed * 0.05f) % (float) (Math.PI * 2.0);
                float t = (float) (0.5 - 0.5 * Math.cos(mPhase));
                float[] hsv = new float[3];
                Color.colorToHSV(0xFF000000 | baseColor, hsv);
                float[] hsv2 = new float[]{(hsv[0] + 180f) % 360f, Math.max(0.8f, hsv[1]), 1f};
                int comp = Color.HSVToColor(hsv2);
                int r = (int) (Color.red(baseColor) * (1f - t) + Color.red(comp) * t);
                int g = (int) (Color.green(baseColor) * (1f - t) + Color.green(comp) * t);
                int b = (int) (Color.blue(baseColor) * (1f - t) + Color.blue(comp) * t);
                sendAllColor(r, g, b);
            }

            mHandler.postDelayed(this, delay);
        }
    };

    private static int presetPreviewColor(int preset1to8) {
        switch (preset1to8) {
            case 1: return 0xFF1744;
            case 2: return 0xFF6D00;
            case 3: return 0xFFD600;
            case 4: return 0x00E676;
            case 5: return 0x00E5FF;
            case 6: return 0x2979FF;
            case 7: return 0xAA00FF;
            default: return 0xFFFFFF;
        }
    }

    private int computeWantBack(boolean screenOn, boolean gamingNow,
            boolean charging, boolean fastCharging, boolean hasActiveNotif,
            String profile, boolean perfSync, boolean gameBoost) {
        if (!screenOn) {
            if (mPrefs.getBoolean(KEY_NOTIF_PULSE, false) && hasActiveNotif) {
                int c = parseInt(mPrefs.getString(KEY_NOTIF_COLOR, "4"), 4, 1, 8);
                return 0x70 + (c - 1);
            }
            String chargeMode = mPrefs.getString(KEY_CHARGE_GLOW, "off");
            boolean wantCharge = ("always".equals(chargeMode) && charging)
                    || ("fast".equals(chargeMode) && fastCharging);
            if (wantCharge) {
                int c = parseInt(mPrefs.getString(KEY_CHARGE_COLOR, "3"), 3, 1, 8);
                return 0x70 + (c - 1);
            }
            return OFF_BACK;
        }

        if (perfSync && !PartsController.PERF_BALANCED.equals(profile)) {
            int c = perfColor8(profile);
            return 0x60 + (c - 1);
        }

        String mode = mPrefs.getString(KEY_BACK_MODE, "off");
        if (gameBoost && gamingNow && "off".equals(mode)) {
            int c = parseInt(mPrefs.getString(KEY_BACK_COLOR, "1"), 1, 1, 8);
            return 0x70 + (c - 1);
        }
        return computeBackEffect(mode);
    }

    private int computeWantShoulder(boolean screenOn, boolean triggersActive,
            boolean gamingNow, boolean gameBoost) {
        if (!screenOn) {
            return OFF_SHOULDER;
        }
        String mode = mPrefs.getString(KEY_SHOULDER_MODE, "off");
        if (gameBoost && gamingNow && "off".equals(mode)) {
            return 0x00b; // touch_game0
        }
        boolean shoulderOn = !mPrefs.getBoolean(KEY_SHOULDER_SYNC, true) || triggersActive;
        return shoulderOn ? computeShoulderEffect(mode) : OFF_SHOULDER;
    }

    private int computeWantFan(boolean screenOn, boolean fanRunning,
            String profile, boolean perfSync) {
        boolean fanLightOn = mPrefs.getBoolean(KEY_FAN_SYNC, true)
                ? fanRunning
                : screenOn;
        if (!fanLightOn) {
            return OFF_FAN;
        }
        if (perfSync && !PartsController.PERF_BALANCED.equals(profile)) {
            int c = perfColorFan(profile);
            return 0x100 + c;
        }
        return computeFanEffect();
    }

    private void scheduleEffect(String prop, int effectId, int delayMs) {
        Runnable r = () -> SystemProperties.set(prop, String.format(Locale.US, "%x", effectId));
        if (delayMs == 0) {
            r.run();
        } else {
            mHandler.postDelayed(r, delayMs);
        }
    }

    private int computeBackEffect(String mode) {
        int color = parseInt(mPrefs.getString(KEY_BACK_COLOR, "1"), 1, 1, 8);
        switch (mode) {
            case "mode0": return 0x60 + (color - 1);
            case "mode1": return 0x70 + (color - 1);
            case "mode2": return 0x80 + (color - 1);
            case "mode7": return 0xe0 + (color - 1);
            case "mode8": return 0x50 + (Math.min(color, 7) - 1);
            default:      return OFF_BACK;
        }
    }

    private int computeShoulderEffect(String mode) {
        int color = parseInt(mPrefs.getString(KEY_SHOULDER_COLOR, "1"), 1, 1, 8);
        switch (mode) {
            case "mode0": return 0x1060 + (color - 1);
            case "mode1": return 0x1070 + (color - 1);
            case "mode2": return 0x1080 + (color - 1);
            case "mode7": return 0x10e0 + (color - 1);
            case "game0": return 0x00b;
            case "game1": return 0x00c;
            case "game2": return 0x00d;
            case "game3": return 0x00e;
            default:      return OFF_SHOULDER;
        }
    }

    private int computeFanEffect() {
        String mode = mPrefs.getString(KEY_FAN_MODE, "off");
        int color = parseInt(mPrefs.getString(KEY_FAN_COLOR, "0"), 0, 0, 15);
        if (color == 14) {
            color = 15; // vendor firmware has 0..d and f (no aw_fan*_e.bin)
        }
        switch (mode) {
            case "default": return ON_FAN_DEFAULT;
            case "mode0":   return 0x100 + color;
            case "mode1":   return 0x30 + color;
            case "mode2":   return 0x20 + color;
            case "mode3":   return 0x40 + color;
            case "mode4":   return 0x110 + color;
            default:        return OFF_FAN;
        }
    }

    private static int perfColor8(String profile) {
        switch (profile) {
            case PartsController.PERF_ULTRA:       return 1;
            case PartsController.PERF_EXTREME:     return 2;
            case "performance":                    return 3;
            default:                               return 4;
        }
    }

    private static int perfColorFan(String profile) {
        switch (profile) {
            case PartsController.PERF_ULTRA:       return 1;
            case PartsController.PERF_EXTREME:     return 2;
            case "performance":                    return 3;
            default:                               return 4;
        }
    }

    private static int parseInt(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(s);
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return def;
        }
    }
}
