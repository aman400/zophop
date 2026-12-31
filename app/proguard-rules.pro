# ==============================================================================
# ZopHop ProGuard / R8 Rules
# ==============================================================================

# ------------------------------------------------------------------------------
# Release Log Stripping
# ------------------------------------------------------------------------------
# Strip android.util.Log calls and their arguments in release builds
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

# Strip standard console prints
-assumenosideeffects class java.io.PrintStream {
    public void println(...);
    public void print(...);
}

-assumenosideeffects class kotlin.io.ConsoleKt {
    public static void print(...);
    public static void println(...);
}

# ------------------------------------------------------------------------------
# Plugin Architecture Keep Rules
# ------------------------------------------------------------------------------
# BuiltInPluginRegistry loads modules listed in META-INF/services via Class.forName(...)
# and accesses their singleton INSTANCE or default constructor.
-keep class * implements dev.zophop.plugin.api.NodePluginModule {
    public static final ** INSTANCE;
    public <init>();
}

# Keep dynamic node executors instantiated by plugins
-keep class * implements dev.zophop.plugin.api.NodeExecutor {
    public <init>(...);
}

# Keep reflection-loaded Android core node executor factory (loaded via Class.forName in PlatformEngine.android.kt)
-keep class dev.zophop.domain.engine.executors.AndroidCoreExecutorFactory {
    public static final ** INSTANCE;
    public dev.zophop.plugin.api.NodeExecutor createExecutor(java.lang.String);
}

# Keep ExternalPluginRegistry constructor loaded via Class.forName in PlatformEngine.android.kt
-keep class dev.zophop.domain.engine.plugin.ExternalPluginRegistry {
    public <init>(android.content.Context);
}

# Keep ChatNotificationHelper method invoked via reflection from PlatformEngine.android.kt
-keep class dev.zophop.domain.engine.executors.ChatNotificationHelper {
    public static final ** INSTANCE;
    public ** dispatchChatNotification(android.content.Context, dev.zophop.domain.engine.ChatNotifyMode, java.lang.String, java.lang.String, dev.zophop.data.ChatMessageEntity, java.util.List, java.lang.String);
}

# Keep ChatMediaStore methods accessed via reflection from PlatformTransfer.android.kt
-keep class dev.zophop.data.ChatMediaStore {
    public static final ** INSTANCE;
    public java.io.File getMediaFile(android.content.Context, java.lang.String);
    public kotlin.Pair getPartFiles(android.content.Context, java.lang.String);
    public boolean commitPartFile(java.io.File, java.io.File, java.io.File);
}

# Preserve AIDL / Plugin API interfaces, parcelables, and reflection helpers
-keep class dev.zophop.plugin.api.INodePluginService { *; }
-keep class dev.zophop.plugin.api.INodePluginService$** { *; }
-keep class dev.zophop.plugin.api.NodePluginManifest { *; }
-keep class dev.zophop.plugin.api.NodePluginManifest$** { *; }
-keep class dev.zophop.plugin.api.ConfigFieldSpec { *; }
-keep class dev.zophop.plugin.api.ConfigFieldSpec$** { *; }
-keep class dev.zophop.plugin.api.CredentialSpec { *; }
-keep class dev.zophop.plugin.api.CredentialSpec$** { *; }
-keep class dev.zophop.plugin.api.NodeCategory { *; }
-keep class dev.zophop.plugin.api.ExecutionContext { *; }
-keep class dev.zophop.plugin.api.NodeExecutionResult { *; }
-keep class dev.zophop.plugin.api.NodeExecutionResult$** { *; }
-keep class dev.zophop.plugin.api.HttpCredentialAdapter { *; }
-keep class dev.zophop.plugin.api.HttpHeaderConfigHelper { *; }
-keep class dev.zophop.plugin.api.ExecutionLogFormatter { *; }
-keep class dev.zophop.plugin.api.UrlSecurityValidator { *; }
-keep class dev.zophop.plugin.api.RegexSafety { *; }

# ------------------------------------------------------------------------------
# Data Models, Domain Serialization, and Entities
# ------------------------------------------------------------------------------
# Keep Room entities/DAOs/Database, Serializable models, and reflection-accessed credential APIs
-keep @androidx.room.Entity class dev.zophop.data.** { *; }
-keep @androidx.room.Dao interface dev.zophop.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep interface dev.zophop.data.CredentialRepository {
    public ** getCredentialById(java.lang.String, ...);
}
-keepclassmembers class dev.zophop.domain.model.Credential {
    public java.util.Map getDataMap();
    public java.lang.String getConfigJson();
}
-keep @kotlinx.serialization.Serializable class dev.zophop.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.zophop.** {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class dev.zophop.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class dev.zophop.domain.engine.NodeExecutionStep { *; }
-keep class dev.zophop.domain.engine.NodeExecutionStep$** { *; }
-keep class dev.zophop.domain.engine.NodeStepState { *; }

# Keep AndroidX / kotlinx.serialization generated serializers & reflection signatures
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# Third-Party Library Suppressions
# ------------------------------------------------------------------------------
-dontwarn androidx.room.paging.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# ------------------------------------------------------------------------------
# P2P Plugin (Ktor CIO / WebSockets, BouncyCastle, ZXing, CameraX)
# ------------------------------------------------------------------------------
# P2pPluginModule and @Serializable models are already kept by the general rules above.
-dontwarn io.ktor.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn java.lang.instrument.**
-dontwarn java.management.**
-dontwarn javax.naming.**
-dontwarn com.google.zxing.**
-dontwarn androidx.camera.**

# ------------------------------------------------------------------------------
# WebRTC, Call Engine, Telecom & Audio/Video Call Libraries
# ------------------------------------------------------------------------------
# WebRTC rules are provided by :core:webrtc consumer-rules.pro.
# Preserve ZopHop WebRTC call engine implementation, signaling, and call plugins
-keep class dev.zophop.feature.calls.engine.** { *; }
-keepclassmembers class dev.zophop.feature.calls.engine.** { *; }
-keep class dev.zophop.feature.calls.domain.** { *; }
-keepclassmembers class dev.zophop.feature.calls.domain.** { *; }
-keep class dev.zophop.plugin.call.** { *; }

# Core Telecom integration
-keep class androidx.core.telecom.** { *; }
-dontwarn androidx.core.telecom.**

# ------------------------------------------------------------------------------
# SQLCipher (JNI callbacks) & BouncyCastle Argon2id / PQC
# ------------------------------------------------------------------------------
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.database.sqlcipher.** { *; }
-keepclassmembers class net.zetetic.database.sqlcipher.** { *; }
-keep class org.bouncycastle.crypto.generators.Argon2BytesGenerator { *; }
-keep class org.bouncycastle.crypto.params.Argon2Parameters { *; }
-keep class org.bouncycastle.crypto.params.Argon2Parameters$Builder { *; }
-keep class org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator { *; }
-keep class org.bouncycastle.crypto.kems.MLKEMGenerator { *; }
-keep class org.bouncycastle.crypto.kems.MLKEMExtractor { *; }
-keep class org.bouncycastle.crypto.params.MLKEM* { *; }
-keep class org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator { *; }
-keep class org.bouncycastle.crypto.signers.MLDSASigner { *; }
-keep class org.bouncycastle.crypto.params.MLDSA* { *; }
-keep class org.bouncycastle.crypto.agreement.X25519Agreement { *; }
-keep class org.bouncycastle.crypto.generators.X25519KeyPairGenerator { *; }
-keep class org.bouncycastle.crypto.params.X25519* { *; }
