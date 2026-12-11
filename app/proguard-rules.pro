# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.pocketzero.**$$serializer { *; }
-keepclassmembers class com.pocketzero.** { *** Companion; }
-keepclasseswithmembers class com.pocketzero.** { kotlinx.serialization.KSerializer serializer(...); }

# Strip verbose/debug logging in release builds. Financial data is never logged, but belt and braces.
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
}
