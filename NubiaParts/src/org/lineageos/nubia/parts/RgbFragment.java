/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import java.util.Locale;

public class RgbFragment extends PreferenceFragmentCompat {
    private static final int[] QUICK_COLORS = {
        0xFF1744, 0xFF6D00, 0xFFD600, 0x00E676,
        0x00E5FF, 0x2979FF, 0xAA00FF, 0xFF00AA, 0xFFFFFF
    };

    private Preference mColorPref;
    private SharedPreferences mPrefs;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.rgb_settings, rootKey);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        mColorPref = findPreference("rgb_custom_color_picker");
        updateColorSummary();
        mColorPref.setOnPreferenceClickListener(p -> {
            showColorPicker();
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.nav_rgb_title);
        updateColorSummary();
    }

    private void updateColorSummary() {
        int c = mPrefs.getInt(RgbController.KEY_CUSTOM_COLOR, RgbController.DEFAULT_CUSTOM_COLOR)
                & 0xFFFFFF;
        mColorPref.setSummary(String.format(Locale.US, "#%06X", c));
    }

    private void showColorPicker() {
        final int initial = mPrefs.getInt(
                RgbController.KEY_CUSTOM_COLOR, RgbController.DEFAULT_CUSTOM_COLOR) & 0xFFFFFF;
        final int[] rgb = {Color.red(initial), Color.green(initial), Color.blue(initial)};

        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(14), pad, dp(8));

        TextView swatch = new TextView(requireContext());
        swatch.setGravity(Gravity.CENTER);
        swatch.setTextSize(15);
        swatch.setHeight(dp(56));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        swatch.setBackground(bg);
        root.addView(swatch);

        SeekBar sbR = addSlider(root, "R", rgb[0], 0xFFFF5252);
        SeekBar sbG = addSlider(root, "G", rgb[1], 0xFF69F0AE);
        SeekBar sbB = addSlider(root, "B", rgb[2], 0xFF448AFF);

        LinearLayout chips = new LinearLayout(requireContext());
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = dp(12);
        root.addView(chips, chipsLp);

        Runnable syncUi = () -> {
            int col = ((rgb[0] & 0xFF) << 16) | ((rgb[1] & 0xFF) << 8) | (rgb[2] & 0xFF);
            bg.setColor(0xFF000000 | col);
            swatch.setText(String.format(Locale.US, "#%06X", col));
            double lum = 0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2];
            swatch.setTextColor(lum > 140 ? Color.BLACK : Color.WHITE);
        };
        syncUi.run();

        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (seekBar == sbR) rgb[0] = progress;
                else if (seekBar == sbG) rgb[1] = progress;
                else if (seekBar == sbB) rgb[2] = progress;
                syncUi.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
        sbR.setOnSeekBarChangeListener(listener);
        sbG.setOnSeekBarChangeListener(listener);
        sbB.setOnSeekBarChangeListener(listener);

        int chipSz = dp(28);
        for (int qc : QUICK_COLORS) {
            Button b = new Button(requireContext());
            GradientDrawable cd = new GradientDrawable();
            cd.setShape(GradientDrawable.OVAL);
            cd.setColor(0xFF000000 | qc);
            cd.setStroke(dp(1), 0x55FFFFFF);
            b.setBackground(cd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(chipSz, chipSz);
            lp.setMargins(dp(3), 0, dp(3), 0);
            b.setOnClickListener(v -> {
                rgb[0] = Color.red(qc);
                rgb[1] = Color.green(qc);
                rgb[2] = Color.blue(qc);
                sbR.setProgress(rgb[0]);
                sbG.setProgress(rgb[1]);
                sbB.setProgress(rgb[2]);
                syncUi.run();
            });
            chips.addView(b, lp);
        }

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.rgb_custom_color_title)
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    int col = ((rgb[0] & 0xFF) << 16) | ((rgb[1] & 0xFF) << 8) | (rgb[2] & 0xFF);
                    mPrefs.edit().putInt(RgbController.KEY_CUSTOM_COLOR, col).apply();
                    updateColorSummary();
                })
                .show();
    }

    private SeekBar addSlider(LinearLayout parent, String label, int val, int tint) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);

        TextView tv = new TextView(requireContext());
        tv.setText(label);
        tv.setTextColor(tint);
        tv.setWidth(dp(24));
        row.addView(tv);

        SeekBar sb = new SeekBar(requireContext());
        sb.setMax(255);
        sb.setProgress(val);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(sb, sbLp);
        parent.addView(row, lp);
        return sb;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
