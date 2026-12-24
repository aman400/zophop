# Preserve kotlinx.serialization models and generated serializers in :feature:chat:transfer
-keep @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep ChatMediaStore methods accessed via reflection from PlatformTransfer.android.kt
-keep class dev.zophop.data.ChatMediaStore {
    public static final ** INSTANCE;
    public java.io.File getMediaFile(android.content.Context, java.lang.String);
    public kotlin.Pair getPartFiles(android.content.Context, java.lang.String);
    public boolean commitPartFile(java.io.File, java.io.File, java.io.File);
}
