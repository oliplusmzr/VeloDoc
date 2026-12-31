# VeloDoc R8 / ProGuard optimization rules

# Keep Kotlin Coroutines internal dispatchers and exception handlers intact
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# Keep AndroidX DataStore Preferences protobuf & serializer classes
-keep class androidx.datastore.preferences.** { *; }
-dontwarn androidx.datastore.**

# Keep Android framework XML Pull Parser interfaces
-keep class org.xmlpull.v1.** { *; }
-dontwarn org.xmlpull.v1.**

# Keep PDFBox Android classes and resources required for lazy text extraction
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**

# Strip verbose and debug logs in release builds for minimal overhead
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
