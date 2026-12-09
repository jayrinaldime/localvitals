# LocalVitals R8 / ProGuard rules

# Preserve kotlinx.serialization generated serializers and DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.watchcompanion.app.**$$serializer { *; }
-keepclassmembers class com.watchcompanion.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.watchcompanion.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve Retrofit service interfaces and method signatures
-keepattributes Signature, Exceptions
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Preserve Room entities, DAOs, and generated database implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Preserve ML Kit / Firebase ComponentRegistrar constructors (R8 full mode strips <init>() otherwise)
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

# Suppress benign warnings from optional OkHttp / Conscrypt / BouncyCastle classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
