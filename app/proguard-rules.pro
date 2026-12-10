# ==============================================================================
# DeviceAtlas R8 / ProGuard 规则（v2.2.0 收紧版）
# 说明：
# - 移除原过宽规则 `-keep class com.atlas.deviceinfo.model.** { *; }`
# - model 包内无反射序列化，仅保留 enum 常量名称与 values/valueOf（供报告/日志使用）
# - 完整保留 Shizuku AIDL、UserService 反射入口及 ShizukuProvider
# - Release 构建通过 -assumenosideeffects 剥离 AtlasLog 调试打点与 Log.v/d
# ==============================================================================

# 1. model 枚举：保留枚举值名称，避免 name/entries 异常；data class 允许 R8 混淆裁剪
-keepclassmembers enum com.atlas.deviceinfo.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 2. 显式 @Keep 注解的类与公开成员
-keep @androidx.annotation.Keep class * {
    public <init>(...);
    public <methods>;
}

# 3. Shizuku AIDL 接口与 Binder Stub/Proxy（跨进程调用禁止混淆与裁剪）
-keep interface com.atlas.deviceinfo.IShizukuTelemetryService { *; }
-keep class com.atlas.deviceinfo.IShizukuTelemetryService$Stub { *; }
-keep class com.atlas.deviceinfo.IShizukuTelemetryService$Stub$Proxy { *; }
-keep class com.atlas.deviceinfo.IShizukuTelemetryService$Default { *; }

# 4. Shizuku UserService 反射入口（通过 ComponentName 按类名反射构造）
-keep class com.atlas.deviceinfo.shizuku.ShizukuTelemetryService {
    public <init>(...);
    public void destroy();
    public int getUid();
    public java.lang.String exec(java.lang.String);
    public java.lang.String readFastDynamic(boolean);
}

# 5. Shizuku SDK（Provider + Binder/AIDL 接口保留）
-keep class rikka.shizuku.ShizukuProvider { *; }
-keep interface rikka.shizuku.server.** { *; }
-keep class rikka.shizuku.server.** { *; }
-keep class moe.shizuku.server.** { *; }
-keep class rikka.shizuku.Shizuku* { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# 6. Release 剥离调试日志（研发线 AtlasLog 与低级别 android.util.Log）
-assumenosideeffects class com.atlas.deviceinfo.data.AtlasLog {
    public void sample(java.lang.String, java.lang.String, float);
    public void failure(java.lang.String);
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
