/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.ComponentName;
import android.content.Context;
import android.os.PowerManager;
import android.os.UserHandle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

/**
 * Registers as a system notification listener (system_app + STATUS_BAR_SERVICE)
 * to drive the screen-off Notification LED pulse without root or user prompts.
 */
public class RgbNotificationHelper extends NotificationListenerService {
    private static final String TAG = "NubiaParts.Notif";

    private Context mContext;
    private PartsController mController;

    void start(Context context, PartsController controller) {
        mContext = context.getApplicationContext();
        mController = controller;
        try {
            registerAsSystemService(
                    mContext,
                    new ComponentName(mContext, RgbNotificationHelper.class),
                    UserHandle.USER_ALL);
        } catch (Exception e) {
            Log.w(TAG, "registerAsSystemService failed", e);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.isOngoing() || !sbn.isClearable()) {
            return;
        }
        PowerManager pm = mContext != null ? mContext.getSystemService(PowerManager.class) : null;
        if (pm != null && !pm.isInteractive() && mController != null) {
            mController.onNotificationStateChanged(true);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (mController == null) {
            return;
        }
        try {
            StatusBarNotification[] active = getActiveNotifications();
            boolean hasClearable = false;
            if (active != null) {
                for (StatusBarNotification n : active) {
                    if (n != null && !n.isOngoing() && n.isClearable()) {
                        hasClearable = true;
                        break;
                    }
                }
            }
            if (!hasClearable) {
                mController.onNotificationStateChanged(false);
            }
        } catch (Exception ignored) {
        }
    }
}
