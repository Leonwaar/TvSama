# TvSama release: shrink + optimise libraries (Compose, Media3, OkHttp) but keep every
# app/provider class intact. Providers rely on Gson, Retrofit interfaces, Room and
# reflection-based adapters whose names must survive.
-dontobfuscate
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable,Exceptions
-keep class fr.nekotv.** { *; }
-keep class com.streamflixreborn.** { *; }
-keep class com.tanasi.** { *; }
-keep class org.libtorrent4j.** { *; }
-keep class org.jellyfin.media3.** { *; }
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class org.chromium.net.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * { @com.google.gson.annotations.SerializedName <fields>; }
-keep class org.jsoup.** { *; }
-keep class fi.iki.elonen.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn **
# Reflection/serialisation-heavy libraries used by provider adapters.
-keep class org.mozilla.javascript.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.xbill.DNS.** { *; }
-keep class okhttp3.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * { *** Companion; kotlinx.serialization.KSerializer serializer(...); }
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-keep class com.bumptech.glide.** { *; }
-keep class com.caverock.androidsvg.** { *; }
# Projector release: verbose/debug logging (provider traces, DoH, per-source decisions)
# builds large strings on every request. Warnings/errors and the in-app journal stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
