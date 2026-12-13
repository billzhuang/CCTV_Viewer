# Keep WebView @JavascriptInterface methods & bridge class intact under R8
-keepattributes *Annotation*,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.billzhuang.telly.MainActivity$VideoBridge {
    public *;
}

# Keep AndroidX PreferenceFragmentCompat instantiated by reflection
-keep class com.billzhuang.telly.SettingsActivity$SettingsFragment {
    *;
}

-dontwarn dalvik.**
