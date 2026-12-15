# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.imtiaz.wallet.**$$serializer { *; }
-keepclassmembers class app.imtiaz.wallet.** {
    *** Companion;
}
-keepclasseswithmembers class app.imtiaz.wallet.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Glance
-keep class app.imtiaz.wallet.widget.** { *; }

# ML Kit on-device OCR
-dontwarn com.google.mlkit.**
