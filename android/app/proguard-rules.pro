# zstd-jni chama de volta classes Java pelo nome (JNI).
-keep class com.github.luben.zstd.** { *; }
# org.json vem do Android.
-dontwarn org.json.**
-dontwarn com.github.luben.zstd.**
