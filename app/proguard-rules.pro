# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.astrobaris.cosmosky.**$$serializer { *; }
-keepclassmembers class dev.astrobaris.cosmosky.** {
    *** Companion;
}
-keepclasseswithmembers class dev.astrobaris.cosmosky.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# WorkManager worker & UnifiedPush service instantiation
-keep class dev.astrobaris.cosmosky.notifications.NotificationWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class dev.astrobaris.cosmosky.notifications.CosmoSkyUnifiedPushService { *; }

# Ktor / OkHttp
-dontwarn io.ktor.**
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn org.slf4j.**
