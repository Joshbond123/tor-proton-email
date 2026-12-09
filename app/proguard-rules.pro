# Keep UniFFI / JNA / Proton Rust Core classes
-keep class uniffi.** { *; }
-keepclassmembers class uniffi.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class com.sun.jna.** { *; }
-dontwarn java.awt.**

# Keep Guardian Project Tor & JTorCtl
-keep class org.torproject.jni.** { *; }
-keep class net.freehaven.tor.control.** { *; }

# Keep IPtProxy Go bindings
-keep class IPtProxy.** { *; }
-keep class go.** { *; }

# Strip debug/verbose/info logs in release builds to prevent metadata leakage
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
