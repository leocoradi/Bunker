# zstd-jni chama de volta classes Java pelo nome (JNI).
-keep class com.github.luben.zstd.** { *; }
# org.json vem do Android.
-dontwarn org.json.**
-dontwarn com.github.luben.zstd.**
# Ponte do llama.cpp: os nomes dos métodos nativos e de IALocal.Saida.pedaco são procurados pelo nome.
-keep class io.github.leocoradi.lampiao.IALocal { native <methods>; }
-keep interface io.github.leocoradi.lampiao.IALocal$Saida { *; }
-keep class * implements io.github.leocoradi.lampiao.IALocal$Saida { boolean pedaco(byte[]); }
