/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

/**
 * Full-screen transparent overlay for dragging the L and R shoulder-trigger
 * touch targets into position.
 */
public class TriggerOverlay {
    private static View sOverlay;

    static void show(Context context, TriggerController controller) {
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, R.string.trigger_overlay_permission, Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(i);
            return;
        }
        if (sOverlay != null) {
            return;
        }

        final Context appCtx = context.getApplicationContext();
        final WindowManager wm = appCtx.getSystemService(WindowManager.class);
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appCtx);

        final FrameLayout root = new FrameLayout(appCtx);
        root.setBackgroundColor(0x55000000);

        final int badgeSize = dp(appCtx, 56);
        final TextView leftBadge = makeBadge(appCtx, "L", 0xDDE53935, badgeSize);
        final TextView rightBadge = makeBadge(appCtx, "R", 0xDD1E88E5, badgeSize);

        root.addView(leftBadge, new FrameLayout.LayoutParams(badgeSize, badgeSize));
        root.addView(rightBadge, new FrameLayout.LayoutParams(badgeSize, badgeSize));

        final LinearLayout bar = new LinearLayout(appCtx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(appCtx, 12), dp(appCtx, 8), dp(appCtx, 12), dp(appCtx, 8));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xDD1E1E1E);
        barBg.setCornerRadius(dp(appCtx, 20));
        bar.setBackground(barBg);

        Button btnSave = new Button(appCtx);
        btnSave.setText(android.R.string.ok);
        Button btnReset = new Button(appCtx);
        btnReset.setText(R.string.trigger_overlay_reset);
        Button btnCancel = new Button(appCtx);
        btnCancel.setText(android.R.string.cancel);
        bar.addView(btnSave);
        bar.addView(btnReset);
        bar.addView(btnCancel);

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        barLp.topMargin = dp(appCtx, 48);
        root.addView(bar, barLp);

        root.post(() -> {
            float w = Math.max(1, root.getWidth());
            float h = Math.max(1, root.getHeight());
            placeBadge(leftBadge,
                    prefs.getFloat(TriggerController.KEY_LX_NORM, TriggerController.DEFAULT_LX) * w,
                    prefs.getFloat(TriggerController.KEY_LY_NORM, TriggerController.DEFAULT_LY) * h,
                    badgeSize);
            placeBadge(rightBadge,
                    prefs.getFloat(TriggerController.KEY_RX_NORM, TriggerController.DEFAULT_RX) * w,
                    prefs.getFloat(TriggerController.KEY_RY_NORM, TriggerController.DEFAULT_RY) * h,
                    badgeSize);
        });

        enableDrag(leftBadge, root, badgeSize);
        enableDrag(rightBadge, root, badgeSize);

        btnReset.setOnClickListener(v -> {
            float w = Math.max(1, root.getWidth());
            float h = Math.max(1, root.getHeight());
            placeBadge(leftBadge, TriggerController.DEFAULT_LX * w,
                    TriggerController.DEFAULT_LY * h, badgeSize);
            placeBadge(rightBadge, TriggerController.DEFAULT_RX * w,
                    TriggerController.DEFAULT_RY * h, badgeSize);
        });

        btnCancel.setOnClickListener(v -> dismiss(wm));

        btnSave.setOnClickListener(v -> {
            float w = Math.max(1, root.getWidth());
            float h = Math.max(1, root.getHeight());
            float lx = (leftBadge.getX() + badgeSize / 2f) / w;
            float ly = (leftBadge.getY() + badgeSize / 2f) / h;
            float rx = (rightBadge.getX() + badgeSize / 2f) / w;
            float ry = (rightBadge.getY() + badgeSize / 2f) / h;
            prefs.edit()
                    .putFloat(TriggerController.KEY_LX_NORM, lx)
                    .putFloat(TriggerController.KEY_LY_NORM, ly)
                    .putFloat(TriggerController.KEY_RX_NORM, rx)
                    .putFloat(TriggerController.KEY_RY_NORM, ry)
                    .apply();
            controller.updateCoords();
            dismiss(wm);
            Toast.makeText(appCtx, R.string.trigger_overlay_saved, Toast.LENGTH_SHORT).show();
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        wm.addView(root, lp);
        sOverlay = root;
    }

    private static void dismiss(WindowManager wm) {
        if (sOverlay != null) {
            try {
                wm.removeViewImmediate(sOverlay);
            } catch (Exception ignored) {
            }
            sOverlay = null;
        }
    }

    private static TextView makeBadge(Context ctx, String label, int color, int size) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(18);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(dp(ctx, 2), Color.WHITE);
        tv.setBackground(d);
        return tv;
    }

    private static void placeBadge(View badge, float cx, float cy, int size) {
        badge.setX(cx - size / 2f);
        badge.setY(cy - size / 2f);
    }

    private static void enableDrag(View badge, View parent, int size) {
        badge.setOnTouchListener(new View.OnTouchListener() {
            private float dX, dY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dX = v.getX() - event.getRawX();
                        dY = v.getY() - event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float nx = Math.max(0, Math.min(parent.getWidth() - size,
                                event.getRawX() + dX));
                        float ny = Math.max(0, Math.min(parent.getHeight() - size,
                                event.getRawY() + dY));
                        v.setX(nx);
                        v.setY(ny);
                        return true;
                }
                return false;
            }
        });
    }

    private static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
}
