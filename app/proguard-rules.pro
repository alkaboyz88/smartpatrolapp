# Project-specific ProGuard rules for SmartPatrol App.
# These rules ensure that SQLCipher, Room, Moshi, and Retrofit work correctly in release builds.

# ==============================================================================
# SQLCipher for Android Rules
# Keep SQLCipher classes and native methods from being obfuscated or stripped.
# ==============================================================================
-keep class net.zetetic.database.sqlcipher.** { *; }
-keep class net.zetetic.database.** { *; }
-keepclassmembers class * extends net.zetetic.database.sqlcipher.SQLiteOpenHelper {
    public <init>(...);
}

# ==============================================================================
# Room Database Rules
# ==============================================================================
-keep class * extends androidx.room.RoomDatabase
-keep class androidx.room.RoomDatabase { *; }
-keep class androidx.sqlite.db.SupportSQLiteOpenHelper$Factory { *; }

# Keep Entity classes inside local package to prevent fields from being renamed,
# which would cause Room mapping to fail if column names are derived from field names.
-keepclassmembers class com.example.data.local.** {
    <fields>;
    <init>(...);
}
-keep class com.example.data.local.** { *; }

# ==============================================================================
# Moshi & Kotlin Reflection Rules (for Supabase DTOs)
# Necessary because remote DTOs rely on Moshi reflection (KotlinJsonAdapterFactory)
# which breaks if fields or classes are obfuscated.
# ==============================================================================
-keep class com.squareup.moshi.** { *; }
-keep class kotlin.reflect.jvm.internal.** { *; }
-keep class kotlin.reflect.** { *; }

# Keep remote API DTO classes intact
-keepclassmembers class com.example.data.remote.** {
    <fields>;
    <init>(...);
}
-keep class com.example.data.remote.** { *; }

# ==============================================================================
# Retrofit and OkHttp Rules
# ==============================================================================
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Retrofit interface methods
-keepclassmembers interface * {
    @retrofit2.http.* <methods>;
}

# Keep OkHttp's platform class members if they use reflection
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
