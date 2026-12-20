# VoiceShield ProGuard / R8 Rules

# Preserve stack traces and line numbers for production crash debugging
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ===================================================================
# Moshi Rules
# ===================================================================
-keepclassmembers class * {
    @com.squareup.moshi.Json *;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class * extends com.squareup.moshi.JsonAdapter
-keep class com.squareup.moshi.** { *; }

# Keep all Remote DTO models
-keep class com.example.data.remote.** { *; }

# ===================================================================
# Retrofit Rules
# ===================================================================
-keep class com.example.data.remote.VoiceDetectionApi { *; }
-keep class com.example.data.remote.RealtimeApi { *; }
-keepclassmembers enum * { *; }
-keep class retrofit2.** { *; }
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}

# ===================================================================
# Room Database & Entity Rules
# ===================================================================
-keep class com.example.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }

# ===================================================================
# Domain & Repository Models
# ===================================================================
-keep class com.example.domain.model.** { *; }
-keep class com.example.data.repository.DeviceProfileConfig { *; }
-keep class com.example.services.call.RealtimeDiagnosticInfo { *; }
-keep class com.example.services.call.CandidateRecording { *; }
-keep class com.example.services.call.WindowLedgerEntry { *; }

# ===================================================================
# OkHttp & Coroutines Rules
# ===================================================================
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepclassmembers class * extends kotlinx.coroutines.CoroutineScope { *; }
