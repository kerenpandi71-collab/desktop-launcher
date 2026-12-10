# keep defaults
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.**

# Liquid Glass (portrait iOS mode): JNI + AGSL shaders
-keep class com.example.liquidglass.** { *; }
-keep class com.example.blur.** { *; }
-keep class com.kerenpandi.desktop.ios.** { *; }
-dontwarn androidx.appcompat.**
-dontwarn com.google.android.material.**
