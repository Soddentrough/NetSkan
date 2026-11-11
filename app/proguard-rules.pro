# Preserve source file & line numbers in release crash reports
-keepattributes SourceFile,LineNumberTable

# Keep kotlinx.serialization generated serializers for Navigation 3 keys and JSON exports
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.soddentrough.netskan.**$$serializer { *; }
-keepclassmembers class io.github.soddentrough.netskan.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.soddentrough.netskan.** {
    kotlinx.serialization.KSerializer serializer(...);
}
