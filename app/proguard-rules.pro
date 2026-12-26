# Keep Kotlinx Serialization models used for YouTube Data API v3 and Google OAuth 2.0
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.visorapps.ytmusic.**$$serializer { *; }
-keepclassmembers class com.visorapps.ytmusic.** {
    *** Companion;
}
-keepclasseswithmembers class com.visorapps.ytmusic.** {
    kotlinx.serialization.KSerializer serializer(...);
}
