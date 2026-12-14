/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

public class PartsActivity extends CollapsingToolbarBaseActivity
        implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private static final String KEY_UI_3D = "ui_mode_3d";
    private static final int MENU_TOGGLE_VIEW = 1001;

    private SharedPreferences mPrefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (savedInstanceState == null) {
            boolean use3d = mPrefs.getBoolean(KEY_UI_3D, true);
            getSupportFragmentManager().beginTransaction().replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    use3d ? new Phone3DFragment() : new PartsFragment()).commit();
        }
        getSupportFragmentManager().addOnBackStackChangedListener(() -> {
            updateTitleFromTop();
            invalidateOptionsMenu();
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
            boolean is3d = is3DModeActive();
            MenuItem item = menu.add(Menu.NONE, MENU_TOGGLE_VIEW, Menu.NONE,
                    is3d ? R.string.menu_switch_classic : R.string.menu_switch_3d);
            item.setIcon(is3d ? R.drawable.ic_view_list : R.drawable.ic_view_3d);
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        return super.onCreateOptionsMenu(menu);
    }

    private boolean is3DModeActive() {
        Fragment cur = getSupportFragmentManager().findFragmentById(
                com.android.settingslib.collapsingtoolbar.R.id.content_frame);
        if (cur instanceof Phone3DFragment) return true;
        if (cur instanceof PartsFragment) return false;
        return mPrefs.getBoolean(KEY_UI_3D, true);
    }

    public void switchToClassicView() {
        mPrefs.edit().putBoolean(KEY_UI_3D, false).apply();
        getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        getSupportFragmentManager().beginTransaction()
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                        new PartsFragment())
                .commit();
        setTitle(R.string.app_name);
        invalidateOptionsMenu();
    }

    public void switchTo3DView() {
        mPrefs.edit().putBoolean(KEY_UI_3D, true).apply();
        getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        getSupportFragmentManager().beginTransaction()
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                        new Phone3DFragment())
                .commit();
        setTitle(R.string.app_name);
        invalidateOptionsMenu();
    }

    public void openSubFragment(@NonNull Fragment fragment) {
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(
                        android.R.animator.fade_in, android.R.animator.fade_out,
                        android.R.animator.fade_in, android.R.animator.fade_out)
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame, fragment)
                .addToBackStack(fragment.getClass().getSimpleName())
                .commit();
    }

    @Override
    public boolean onPreferenceStartFragment(
            @NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        final Bundle args = pref.getExtras();
        final Fragment fragment = getSupportFragmentManager().getFragmentFactory().instantiate(
                getClassLoader(), pref.getFragment());
        fragment.setArguments(args);
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(
                        android.R.animator.fade_in, android.R.animator.fade_out,
                        android.R.animator.fade_in, android.R.animator.fade_out)
                .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame, fragment)
                .addToBackStack(pref.getKey())
                .commit();
        if (pref.getTitle() != null) {
            setTitle(pref.getTitle());
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == MENU_TOGGLE_VIEW) {
            if (is3DModeActive()) {
                switchToClassicView();
            } else {
                switchTo3DView();
            }
            return true;
        }
        if (item.getItemId() == android.R.id.home) {
            FragmentManager fm = getSupportFragmentManager();
            if (fm.getBackStackEntryCount() > 0) {
                fm.popBackStack();
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    private void updateTitleFromTop() {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() == 0) {
            setTitle(R.string.app_name);
            return;
        }
        Fragment top = fm.findFragmentById(
                com.android.settingslib.collapsingtoolbar.R.id.content_frame);
        if (top instanceof PreferenceFragmentCompat) {
            PreferenceFragmentCompat pfc = (PreferenceFragmentCompat) top;
            if (pfc.getPreferenceScreen() != null
                    && pfc.getPreferenceScreen().getTitle() != null) {
                setTitle(pfc.getPreferenceScreen().getTitle());
            }
        }
    }
}
