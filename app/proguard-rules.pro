# SyncMusic R8 / ProGuard rules
# Keep source file and line numbers for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable

# Preserve kotlinx.serialization metadata and serializers for domain/data models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class com.syncmusic.** {
    *** Companion;
}
-keepclasseswithmembers class com.syncmusic.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.syncmusic.**$$serializer { *; }
-keepclassmembers class com.syncmusic.** {
    *** write$Self*(...);
}
