# ProGuard / R8 rules for Pilot

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.rinceyuan.pilot.data.**$$serializer { *; }
-keepclassmembers class io.github.rinceyuan.pilot.data.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.rinceyuan.pilot.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Google Tink HPKE & AndroidKeystore AEAD primitives
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Strip verbose / debug / info logging from release builds (AHP payloads may include
# tool inputs and local file paths). Warnings and errors are kept for diagnostics.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# WorkManager workers instantiated via reflection
-keep class io.github.rinceyuan.pilot.service.PinnedSessionRefreshWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Xiaomi wearable SDK: AIDL stubs and parcelables are bound by Mi Fitness across processes.
-keep class com.xiaomi.xms.wearable.** { *; }
-dontwarn com.xiaomi.xms.wearable.**
