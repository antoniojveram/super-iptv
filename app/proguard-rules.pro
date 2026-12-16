# Super IPTV ProGuard rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class org.json.** { *; }
