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

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room (WorkManager's WorkDatabase_Impl) is created reflectively through its no-arg constructor;
# R8 full mode drops it otherwise and the app crashes at startup in WorkManagerInitializer.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# WorkManager workers instantiated via reflection
-keep class io.github.rinceyuan.pilot.service.PinnedSessionRefreshWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Xiaomi wearable SDK: AIDL stubs and parcelables are bound by Mi Fitness across processes.
-keep class com.xiaomi.xms.wearable.** { *; }
-dontwarn com.xiaomi.xms.wearable.**
