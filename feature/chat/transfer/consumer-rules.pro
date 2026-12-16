# Preserve kotlinx.serialization models and generated serializers in :feature:chat:transfer
-keep @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** {
    *** Companion;
}
-keepclasseswithmembers @kotlinx.serialization.Serializable class dev.zophop.feature.chat.transfer.** {
    kotlinx.serialization.KSerializer serializer(...);
}
