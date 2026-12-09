-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Preserve WebView JavascriptInterface bridge methods under R8 minification
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.tubetv.browser.browser.TubeWebViewController$TubeBridge { *; }

# Media3 ExoPlayer & HLS/DASH extractors
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
