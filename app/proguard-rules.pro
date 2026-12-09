# 默认混淆关闭（release isMinifyEnabled=false），以下规则仅在开启混淆时生效

# kotlinx-serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class com.wwmm.app.**$$serializer { *; }
-keepclassmembers class com.wwmm.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.wwmm.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# libsu
-keep class com.topjohnwu.superuser.** { *; }
