# Growzer Browser ProGuard / R8 Rules
# Note: isMinifyEnabled is currently false in app/build.gradle.kts.
# These rules protect WebView JS bridges, serialization, and crash stack traces
# whenever R8/ProGuard shrinking is enabled for release builds.

# Keep all WebView @JavascriptInterface bridges & methods (UserscriptExecutionEngine, GrowzerAdGuardBridge)
-keepattributes JavascriptInterface
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.example.userscripts.UserscriptExecutionEngine$* {
    public *;
}
-keepclassmembers class com.example.viewmodel.BrowserViewModel$GrowzerAdGuardBridge {
    public *;
}
-keepclassmembers class com.example.viewmodel.BrowserViewModel$GrowzerVideoPipBridge {
    public *;
}

# Keep Moshi / Room generated metadata safe under shrinking
-keepclassmembers class com.squareup.moshi.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn okhttp3.**
-dontwarn okio.**

# Preserve readable crash line numbers in release builds
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
