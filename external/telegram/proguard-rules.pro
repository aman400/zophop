# Strip android.util.Log calls and console prints in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
    public static java.lang.String getStackTraceString(java.lang.Throwable);
    public static int println(...);
}

-assumenosideeffects class java.io.PrintStream {
    public void println(...);
    public void print(...);
}

# Keep external plugin service & manifest/IPC APIs
-keep class dev.zophop.plugin.telegram.TelegramNodePluginService { *; }
-keep class * implements dev.zophop.plugin.api.NodePluginModule {
    public static final ** INSTANCE;
    public <init>();
}
-keep class * implements dev.zophop.plugin.api.NodeExecutor {
    public <init>(...);
}
-keep class dev.zophop.plugin.api.** { *; }
-keep @kotlinx.serialization.Serializable class dev.zophop.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.zophop.** {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class dev.zophop.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
