package com.billzhuang.telly;

import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Objects;

public class SettingsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getSupportFragmentManager()
                .beginTransaction()
                .replace(android.R.id.content, new SettingsFragment())
                .commit();
    }

    public static class SettingsFragment extends PreferenceFragmentCompat
            implements SharedPreferences.OnSharedPreferenceChangeListener {
        private float uiScale = 1f;
        private float textScale = 1f;
        private int cachedAccent = UiThemeHelper.DEFAULT_ACCENT_COLOR;
        private ViewTreeObserver.OnGlobalFocusChangeListener focusListener;
        private final Runnable delayedAccentRefresh = this::applyAccentToSettings;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences, rootKey);

            Preference versionPref = findPreference("version");
            if (versionPref != null) {
                versionPref.setSummary("Version " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")");
            }
            Preference systemInfo = findPreference("info");
            if (systemInfo != null) {
                String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
                String webViewVer = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    PackageInfo pkg = WebView.getCurrentWebViewPackage();
                    if (pkg != null) {
                        webViewVer = pkg.versionName;
                    }
                }
                systemInfo.setSummary(UiThemeHelper.formatSystemInfoSummary(
                        Build.VERSION.RELEASE, abi, webViewVer));
            }
            applyColorEntries();
        }

        @Override
        public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            uiScale = TvStyleHelper.computeScaleFromMetrics(getResources().getDisplayMetrics());
            updateThemeCache();
            RecyclerView listView = getListView();
            listView.setClipToPadding(false);
            int padV = TvStyleHelper.dpToPx(getResources(), 24);
            listView.setPadding(0, padV, 0, padV);
            listView.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                @Override
                public void onChildViewAttachedToWindow(@NonNull View child) {
                    if (isAdded()) {
                        styleRow(child);
                    }
                }

                @Override
                public void onChildViewDetachedFromWindow(@NonNull View child) {
                }
            });
            focusListener = (oldFocus, newFocus) -> {
                if (!isAdded() || getView() == null || newFocus == null) {
                    return;
                }
                RecyclerView lv = getListView();
                View row = newFocus;
                ViewParent parent = row.getParent();
                while (parent != null && parent != lv) {
                    if (!(parent instanceof View)) {
                        return;
                    }
                    row = (View) parent;
                    parent = row.getParent();
                }
                if (parent == lv) {
                    styleRow(row);
                }
            };
            listView.getViewTreeObserver().addOnGlobalFocusChangeListener(focusListener);
            view.post(() -> {
                if (!isAdded() || getView() == null) {
                    return;
                }
                getListView().scrollToPosition(0);
                applyAccentToSettings();
            });
        }

        @Override
        public void onDestroyView() {
            RecyclerView lv = getListView();
            if (lv != null) {
                lv.removeCallbacks(delayedAccentRefresh);
                if (focusListener != null) {
                    ViewTreeObserver vto = lv.getViewTreeObserver();
                    if (vto.isAlive()) {
                        vto.removeOnGlobalFocusChangeListener(focusListener);
                    }
                    focusListener = null;
                }
            }
            super.onDestroyView();
        }

        private void updateThemeCache() {
            SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(requireContext());
            int size = UiThemeHelper.mapTextSizeOption(sp.getString("text_size", "1"));
            textScale = size / 22f;
            cachedAccent = UiThemeHelper.parseHexColor(
                    sp.getString("theme_color", "#FF5DA9E9"),
                    UiThemeHelper.DEFAULT_ACCENT_COLOR);
        }

        private void styleRow(View row) {
            if (!isAdded()) {
                return;
            }
            String styleKey = cachedAccent + "|" + textScale;
            if (styleKey.equals(row.getTag(R.id.tag_row_style))) {
                return;
            }
            row.setTag(R.id.tag_row_style, styleKey);
            if (row.findViewById(android.R.id.widget_frame) == null) {
                View title = row.findViewById(android.R.id.title);
                if (title instanceof TextView) {
                    ((TextView) title).setTextColor(cachedAccent);
                    setPx((TextView) title, 16);
                }
                return;
            }
            row.setBackground(TvStyleHelper.focusCardDrawable(
                    getResources(), 12, TvStyleHelper.CARD_BG_DARK, cachedAccent, false));
            tintSwitches(row, cachedAccent);
            View title = row.findViewById(android.R.id.title);
            if (title instanceof TextView) {
                setPx((TextView) title, 22);
            }
            View summary = row.findViewById(android.R.id.summary);
            if (summary instanceof TextView) {
                setPx((TextView) summary, 16);
            }
        }

        private void setPx(TextView tv, float base) {
            TvStyleHelper.setTvTextSize(tv, base, uiScale, textScale);
        }

        private void tintSwitches(View v, int accent) {
            if (v instanceof SwitchCompat) {
                SwitchCompat sc = (SwitchCompat) v;
                sc.setThumbTintList(ColorStateList.valueOf(accent));
                sc.setTrackTintList(ColorStateList.valueOf(
                        Color.argb(0x66, Color.red(accent), Color.green(accent), Color.blue(accent))));
                return;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    tintSwitches(g.getChildAt(i), accent);
                }
            }
        }

        private void applyColorEntries() {
            Preference p = findPreference("theme_color");
            if (!(p instanceof ListPreference)) {
                return;
            }
            ListPreference tp = (ListPreference) p;
            CharSequence[] labels = getResources().getTextArray(R.array.theme_color);
            CharSequence[] values = getResources().getTextArray(R.array.theme_color_values);
            CharSequence[] entries = new CharSequence[labels.length];
            for (int i = 0; i < labels.length; i++) {
                int color;
                try {
                    color = Color.parseColor(values[i].toString());
                } catch (Exception e) {
                    color = 0xFF5DA9E9;
                }
                SpannableString ss = new SpannableString("●  " + labels[i]);
                ss.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                entries[i] = ss;
            }
            tp.setEntries(entries);
        }

        private void applyAccentToSettings() {
            if (!isAdded() || getView() == null) {
                return;
            }
            RecyclerView list = getListView();
            if (list == null) {
                return;
            }
            for (int i = 0; i < list.getChildCount(); i++) {
                styleRow(list.getChildAt(i));
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            Objects.requireNonNull(getPreferenceScreen().getSharedPreferences())
                    .registerOnSharedPreferenceChangeListener(this);
        }

        @Override
        public void onPause() {
            super.onPause();
            Objects.requireNonNull(getPreferenceScreen().getSharedPreferences())
                    .unregisterOnSharedPreferenceChangeListener(this);
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
            if (!isAdded() || getView() == null) {
                return;
            }
            if ("text_size".equals(key)) {
                updateThemeCache();
                applyAccentToSettings();
            } else if ("theme_color".equals(key)) {
                updateThemeCache();
                applyAccentToSettings();
                RecyclerView lv = getListView();
                if (lv != null) {
                    lv.removeCallbacks(delayedAccentRefresh);
                    lv.postDelayed(delayedAccentRefresh, 200);
                }
            }
            Toast.makeText(getContext(), "已生效", Toast.LENGTH_SHORT).show();
        }
    }
}
