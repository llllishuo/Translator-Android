# 本项目 release 未开启混淆（isMinifyEnabled = false）。
# 若以后开启 R8，需要保留 http 客户端与 JSON 相关反射入口：
-keepattributes *Annotation*
-keep class org.json.** { *; }
-dontwarn org.json.**
