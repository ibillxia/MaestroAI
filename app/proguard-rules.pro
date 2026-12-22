# ProGuard / R8 rules for MaestroAI.
#
# This file was missing while app/build.gradle.kts already referenced
# it in the release build type, so `assembleRelease` could not run.
# Release builds have minifyEnabled=true since P1 batch 3 and CI
# builds assembleRelease, so these rules are live: they keep R8
# from silently breaking Gson / Retrofit / ExoPlayer / LiteRT-LM.
# Keep this file in sync with the dependency list in
# gradle/libs.versions.toml.

# --- Gson: data models are (de)serialised by field name ---
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.maestro.ai.data.model.** { *; }
-keepclassmembers class com.maestro.ai.data.model.** { *; }

# --- Retrofit: service interfaces + Gson converter ---
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn javax.annotation.**

# --- Media3 / ExoPlayer ---
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# --- LiteRT-LM / Gemma ---
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.**

# --- Coil ---
-keep class coil3.** { *; }
-dontwarn coil3.**

# --- CameraX ---
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# --- Kotlin / Compose (kept by the Android Gradle plugin in most
# cases; listed here so a future minifyEnabled=true does not rely
# on that implicitly) ---
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**
