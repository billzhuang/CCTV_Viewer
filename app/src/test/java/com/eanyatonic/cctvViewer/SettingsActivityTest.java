package com.eanyatonic.cctvViewer;

import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.widget.SwitchCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class SettingsActivityTest {

    @Test
    public void displaysAllPreferencesAndHandlesPreferenceChanges() {
        ActivityController<SettingsActivity> controller =
                Robolectric.buildActivity(SettingsActivity.class).create().start().resume().visible();
        SettingsActivity activity = controller.get();
        ShadowLooper.idleMainLooper();

        SettingsActivity.SettingsFragment fragment = (SettingsActivity.SettingsFragment)
                activity.getSupportFragmentManager().findFragmentById(android.R.id.content);
        assertNotNull(fragment);

        // Verify all expected preferences exist and X5 preferences are gone
        assertNotNull(fragment.findPreference("text_size"));
        assertNotNull(fragment.findPreference("theme_color"));
        assertNotNull(fragment.findPreference("direct_channel_change"));
        assertNotNull(fragment.findPreference("native_player"));
        assertNotNull(fragment.findPreference("about"));
        Preference version = fragment.findPreference("version");
        assertNotNull(version);
        assertTrue(version.getSummary().toString().contains(BuildConfig.VERSION_NAME));
        Preference info = fragment.findPreference("info");
        assertNotNull(info);
        assertTrue(info.getSummary().toString().startsWith("Android "));
        assertNull(fragment.findPreference("use_x5"));
        assertNull(fragment.findPreference("dual_webview"));

        ListPreference themePref = fragment.findPreference("theme_color");
        assertNotNull(themePref);
        assertEquals(8, themePref.getEntries().length);
        assertTrue(themePref.getEntries()[0].toString().startsWith("●"));

        // Layout RecyclerView so child rows attach and styleRow + tintSwitches execute
        RecyclerView list = fragment.getListView();
        list.measure(
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1920, 1080);
        ShadowLooper.idleMainLooper();
        assertTrue(list.getChildCount() > 0);

        // Trigger focus changes on rows and ensure a SwitchCompat inside a real row's widget_frame is tinted
        boolean injectedSwitch = false;
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            row.requestFocus();
            View wf = row.findViewById(android.R.id.widget_frame);
            if (!injectedSwitch && wf instanceof ViewGroup) {
                SwitchCompat sw = new SwitchCompat(activity);
                ((ViewGroup) wf).addView(sw);
                sw.requestFocus();
                injectedSwitch = true;
            }
        }

        // Change text_size, theme_color, direct_channel_change, native_player
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().putString("text_size", "3").apply();
        assertEquals("已生效", ShadowToast.getTextOfLatestToast());

        prefs.edit().putString("theme_color", "#FF4CAF50").apply();
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertEquals("已生效", ShadowToast.getTextOfLatestToast());

        prefs.edit().putBoolean("native_player", false).apply();
        prefs.edit().putBoolean("direct_channel_change", false).apply();

        // Pause / resume / destroy lifecycle
        controller.pause().resume().pause().stop().destroy();
    }
}
