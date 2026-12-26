-keepattributes *Annotation*, InnerClasses, Signature, Exceptions

# kotlinx.serialization
-keep,includedescriptorclasses class com.kolstr.m3iptv.**$$serializer { *; }
-keepclassmembers class com.kolstr.m3iptv.** {
    *** Companion;
}
-keepclasseswithmembers class com.kolstr.m3iptv.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3 FFmpeg decoder extension (loaded reflectively by DefaultRenderersFactory)
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
