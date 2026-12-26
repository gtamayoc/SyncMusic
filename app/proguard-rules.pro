# SyncMusic R8 / ProGuard rules
# Keep source file and line numbers for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable

# Preserve kotlinx.serialization metadata and serializers for domain/data models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class com.giutaca123.syncmusic.** {
    *** Companion;
}
-keepclasseswithmembers class com.giutaca123.syncmusic.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.giutaca123.syncmusic.**$$serializer { *; }
-keepclassmembers class com.giutaca123.syncmusic.** {
    *** write$Self*(...);
}
