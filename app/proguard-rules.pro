# ZVER Camera R8 / ProGuard Rules

# CameraX, Camera2 Interop & OEM Extensions
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.core.impl.** { *; }
-keep class androidx.camera.extensions.** { *; }
-keepclassmembers class * implements androidx.camera.extensions.impl.** { *; }

# ML Kit JNI & Native Registrars (bundled offline models)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keepclassmembers class * {
    @com.google.android.apps.common.proguard.UsedByNative *;
}
-dontwarn com.google.mlkit.**

# Media3 (ExoPlayer, PlayerView, SonicAudioProcessor WSOLA)
-keep class androidx.media3.common.audio.SonicAudioProcessor { *; }
-keep class androidx.media3.common.audio.Sonic { *; }
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.ui.PlayerView { *; }
-dontwarn androidx.media3.**

# RootBeer JNI
-keep class com.scottyab.rootbeer.** { *; }
-dontwarn com.scottyab.rootbeer.**

# AndroidX Startup, WorkManager, Room, ProcessLifecycle, Emoji2, ProfileInstaller
-keep class androidx.startup.** { *; }
-keep class * implements androidx.startup.Initializer { *; }
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.ListenableWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }
-keep class * extends androidx.work.WorkerFactory { *; }
-keep class androidx.room.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomOpenHelper$Delegate { *; }
-keep class androidx.lifecycle.ProcessLifecycleInitializer { *; }
-keep class androidx.lifecycle.ProcessLifecycleOwner** { *; }
-keep class androidx.emoji2.** { *; }
-keep class androidx.profileinstaller.** { *; }

# Firebase Components (ML Kit registrar discovery)
-keep class com.google.firebase.components.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }

# OkHttp 4.10
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Coroutines & Serialization / Reflection safety
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Isolated Sandbox Service (:sandbox_media) & ScreenStealthGuard (Часть Л)
-keep class com.example.sandbox.** { *; }
-keepclassmembers class com.example.security.ScreenStealthGuard { *; }

# Post-Quantum X-Wing & ZVB2 Backup Engine (Часть М)
-keep class com.example.crypto.PostQuantumXWing { *; }
-keep class com.example.crypto.PostQuantumXWing$* { *; }
-keep class com.example.crypto.ZverBackupEngine { *; }
-keep class com.example.crypto.ZverBackupEngine$* { *; }
