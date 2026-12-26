# Keep attributes, generics, and annotations needed by Firebase, Kotlin reflection, and JSON serializers
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keepattributes SourceFile,LineNumberTable

# Keep DAK engine, network, and data models intact for R8 release builds
-keep class com.barshon.dak.engine.** { *; }
-keep class com.barshon.dak.network.** { *; }
-keep class com.barshon.dak.data.** { *; }

# Keep ALL Dak app classes (models, ViewModel, UI, crash screen) for Firebase
# Realtime Database serialization, JSON parsing and release builds.
-keep class com.barshon.dak.** { *; }
-keepclassmembers class com.barshon.dak.** { *; }
-keep class com.logictech.dak.engine.** { *; }
-keep class com.logictech.dak.network.** { *; }
-keep class com.logictech.dak.data.** { *; }

# Keep Kotlin enums & Metadata intact
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class kotlin.Metadata { *; }

# Keep @Keep annotated classes and members
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

# Keep org.json / Gson / Kotlinx Serialization models
-keep class org.json.** { *; }
-keep class com.google.gson.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers class ** {
    @kotlinx.serialization.** *;
}
-keepclasseswithmembers class * {
    public static kotlinx.serialization.KSerializer serializer();
}
-dontwarn com.google.gson.**
-dontwarn kotlinx.serialization.**

# Keep Firebase Realtime Database & Firebase Core classes/signatures
-keep class com.google.firebase.** { *; }
-keepclassmembers class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Keep Google Play Services Nearby Connections, Ads, UMP, Play Core In-App Updates & GMS Base
# NOTE (v28): broad com.barshon.dak.** keep intentionally NOT narrowed yet —
# Firebase RTDB reflection + no local device/R8 test makes narrowing unsafe
# to ship blind. Narrow only with a release-build device test (audit P1-29).
-keep class com.google.android.gms.nearby.** { *; }
-keepclassmembers class com.google.android.gms.nearby.** { *; }
-keep class com.google.android.gms.ads.** { *; }
-keepclassmembers class com.google.android.gms.ads.** { *; }
-keep class com.google.android.ump.** { *; }
-keepclassmembers class com.google.android.ump.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.android.play.core.** { *; }
-keepclassmembers class com.google.android.play.core.** { *; }
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.ump.**
-dontwarn com.google.android.play.core.**
# AdMob mediation adapters (Unity Ads + Meta Audience Network, PR #86).
# Meta AN references com.facebook.infer.annotation.Nullsafe* annotations
# that are not shipped in the adapter AAR; without dontwarn R8 fails the
# release build with missing-class errors (CI #160). The annotations are
# compile-time only, so ignoring them is safe.
-dontwarn com.facebook.infer.annotation.**
-keep class com.facebook.ads.** { *; }
-keepclassmembers class com.facebook.ads.** { *; }
-dontwarn com.facebook.ads.**
-keep class com.google.ads.mediation.facebook.** { *; }
-keep class com.unity3d.ads.** { *; }
-keepclassmembers class com.unity3d.ads.** { *; }
-dontwarn com.unity3d.ads.**
-keep class com.google.ads.mediation.unity.** { *; }
