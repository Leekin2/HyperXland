# Keep Xposed entry points
-keep class de.robv.android.xposed.** { *; }
-keep class * implements de.robv.android.xposed.IXposedHookLoadPackage { *; }
-keep class * implements de.robv.android.xposed.IXposedHookInitPackageResources { *; }
-keep class * implements de.robv.android.xposed.IXposedHookZygoteInit { *; }

# Keep all Xposed module classes except lab-only hooks (stripped when BuildConfig.LAB == false).
-keep class !io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.LabNotificationHooks*,!io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.LabSpectrumProbe*,io.github.leekin2.xhyperisland.xposed.** { *; }

# Keep simple names of BaseHook subclasses outside .xposed (e.g. pet/CatIslandHook) for
# StatusReport and HookManager.
-keepnames class * extends io.github.leekin2.xhyperisland.xposed.hook.BaseHook

# libxposed reads this entry point from META-INF/xposed/java_init.list.
-keep class io.github.leekin2.xhyperisland.xposed.HyperIslandModule { *; }

# ScreenRecorderControlClient binds this service by the fixed class-name string in
# ScreenRecorderContract. Keep the complete IPC contract stable so the optimized
# manifest and the target recorder process always agree on the component name.
-keep class io.github.leekin2.xhyperisland.screenrecorder.ScreenRecorderControlService { *; }
-keep class io.github.leekin2.xhyperisland.screenrecorder.ScreenRecorderContract { *; }
-keep class io.github.leekin2.xhyperisland.screenrecorder.RecorderSnapshot { *; }

# Our own errors have to be readable in the logs people send.
-keepnames class io.github.leekin2.xhyperisland.** extends java.lang.Throwable

# Preserve metadata used by Kotlin/Compose and libxposed callback discovery.
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
