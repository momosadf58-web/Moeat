# kotlinx.serialization: generierte Serializer behalten
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class de.mo.moeat.**$$serializer { *; }
-keepclassmembers class de.mo.moeat.** { *** Companion; }
-keepclasseswithmembers class de.mo.moeat.** { kotlinx.serialization.KSerializer serializer(...); }
