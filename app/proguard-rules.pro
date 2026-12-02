-dontwarn io.github.libxposed.annotation.**
-dontwarn io.github.libxposed.api.**

-adaptresourcefilecontents META-INF/xposed/java_init.list

-keep public class com.alwayson.screen.xposed.AlwaysOnXposedEntry {
    public <init>();
}

-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

-keep class io.github.libxposed.service.** { *; }
