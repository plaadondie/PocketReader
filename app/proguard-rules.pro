# 阅词阅读器 ProGuard 规则
# release 未开启 minify，此文件主要为后续开启混淆时保留关键类

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *