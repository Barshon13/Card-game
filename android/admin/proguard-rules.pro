# Dak Admin release R8 rules. Mirrors the :app approach: broad keeps
# for our own + Firebase classes (RTDB/Auth reflection), because there
# is no device R8 test for Admin; narrowing needs one first.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# Keep line numbers for crash reports, but not real source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keep class com.barshon.dak.admin.** { *; }
-keepclassmembers class com.barshon.dak.admin.** { *; }

-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class kotlin.Metadata { *; }

-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

-keep class org.json.** { *; }
-keep class com.google.firebase.** { *; }
-keepclassmembers class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
