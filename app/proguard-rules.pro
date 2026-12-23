# Lyricly Release Hardening & Anti-Reverse-Engineering Rules

# Repackage & obfuscate class structure while hiding original source file names
-repackageclasses ''
-allowaccessmodification
-overloadaggressively
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Strip verbose/debug/info/warning logs in release APK builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int wtf(...);
}

# Preserve Android entry points & services
-keep public class com.example.MainActivity { public *; }
-keep public class com.example.service.LyricsOverlayService { public *; }
-keep public class com.example.service.MusicNotificationListenerService { public *; }
-keep public class com.example.service.LyricsQuickSettingsTileService { public *; }

# Preserve Moshi generated adapters and API DTOs
-keep class com.example.data.*JsonAdapter { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }

# Preserve Room entities & generated database implementation
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * {
    @androidx.room.Dao *;
}

# Keep Retrofit interfaces & OkHttp clean
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
