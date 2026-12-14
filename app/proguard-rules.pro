# keep defaults
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.**

# JNI entry points are looked up by their exact JVM names from the Rust library.
-keep class com.kerenpandi.desktop.RustEngine { *; }
