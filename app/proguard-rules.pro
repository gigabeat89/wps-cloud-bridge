# Keep kotlinx serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class th.gigabeat.wpscloudbridge.data.cloud.** {
    kotlinx.serialization.KSerializer serializer(...);
}
