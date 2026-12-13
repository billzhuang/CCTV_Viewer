# Keep WebView @JavascriptInterface methods & bridge class intact under R8
-keepattributes *Annotation*,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.eanyatonic.cctvViewer.MainActivity$VideoBridge {
    public *;
}

# Keep AndroidX PreferenceFragmentCompat instantiated by reflection
-keep class com.eanyatonic.cctvViewer.SettingsActivity$SettingsFragment {
    *;
}

-dontwarn dalvik.**
