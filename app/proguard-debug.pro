# debug 包只裁剪压缩，不改名，堆栈与日志里的类名仍可对照源码。
-dontobfuscate

-keepattributes SourceFile,LineNumberTable

# Debug设备HTTP请求头探针的命令入口。
-keep class com.x.ai.DeviceUaProbe { public static void main(java.lang.String[]); }
-keep class com.x.feature.wechat.ApiCodecProbe { public static void main(java.lang.String[]); }
-keep class com.x.ai.AiToolsProbe { public static void main(java.lang.String[]); }
-keep class com.x.ai.AiImageProbe { public static void main(java.lang.String[]); }
