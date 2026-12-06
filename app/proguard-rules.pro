-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-dontwarn org.slf4j.**

# kotlinx.serialization: inventory model is persisted as JSON
-keepclassmembers class ch.rolfwalker.networkscan.inventory.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ch.rolfwalker.networkscan.inventory.**$$serializer { *; }
