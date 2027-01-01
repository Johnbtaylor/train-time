-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class uk.commute.railtracker.**$$serializer { *; }
-keepclassmembers class uk.commute.railtracker.** {
    *** Companion;
}
-keepclasseswithmembers class uk.commute.railtracker.** {
    kotlinx.serialization.KSerializer serializer(...);
}
