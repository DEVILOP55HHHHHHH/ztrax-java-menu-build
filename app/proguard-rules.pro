-dontobfuscate
-ignorewarnings
-keep class com.bgmi.** { *; }
-keep class com.pubgm.** { *; }
-keep class net_62v.** { *; }
-keep interface net_62v.** { *; }
-keep class top.bienvenido.** { *; }
-keep interface top.bienvenido.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-keep class com.github.tiann.** { *; }
-keep class me.weishu.reflection.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
