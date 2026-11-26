# kotlinx.serialization: conserva los serializadores generados de los modelos
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class mx.uabc.seed2grow.data.model.**$$serializer { *; }
-keepclassmembers class mx.uabc.seed2grow.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class mx.uabc.seed2grow.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
