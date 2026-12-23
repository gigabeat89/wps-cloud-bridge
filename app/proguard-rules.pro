# Preserve line numbers and annotations for readable crash traces and runtime metadata
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, SourceFile, LineNumberTable

# kotlinx.serialization (all @Serializable models across data, domain, and sync)
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class th.gigabeat.wpscloudbridge.**$$serializer { *; }
-keepclassmembers class th.gigabeat.wpscloudbridge.** {
    *** Companion;
}
-keepclasseswithmembers class th.gigabeat.wpscloudbridge.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class th.gigabeat.wpscloudbridge.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Keep app enums intact for Room TypeConverters, DataStore prefs, and rememberSaveable
-keep enum th.gigabeat.wpscloudbridge.** { *; }

# Keep WorkManager workers instantiated by class name across app updates
-keep class th.gigabeat.wpscloudbridge.sync.SyncUploadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Room database & entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class th.gigabeat.wpscloudbridge.** { *; }

# OkHttp / Okio optional JVM TLS provider classes
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn java.nio.file.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
