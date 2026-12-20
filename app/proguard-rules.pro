# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Preserve annotations and generic signatures for Room, Moshi, and Firebase serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep @Keep-annotated Firebase / Firestore DTOs
-keep @androidx.annotation.Keep class * { *; }

# Keep Room database implementations and entity fields
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class com.omkar.dairy.data.entity.** { *; }

# Keep Moshi adapters and domain models used in serialization
-keepclassmembers class com.omkar.dairy.domain.model.** { *; }
-keep class **JsonAdapter { *; }

# Keep Firebase App Check provider factories loaded reflectively
-keep class com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory {
    public static ** getInstance();
}
-keep class com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory {
    public static ** getInstance();
}
