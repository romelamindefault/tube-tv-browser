-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# GeckoView & Mozilla native bindings
-keep class org.mozilla.geckoview.** { *; }
-keep class org.mozilla.gecko.** { *; }
-dontwarn org.mozilla.**

# Media3 ExoPlayer & HLS/DASH extractors
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# GeckoView transitive snakeyaml references desktop java.beans
-dontwarn java.beans.**
-dontwarn org.yaml.snakeyaml.**
