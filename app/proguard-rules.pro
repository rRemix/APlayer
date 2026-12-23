# bugly
# https://bugly.qq.com/docs/user-guide/instruction-manual-android/
-keep public class com.tencent.bugly.** { *; }
-dontwarn com.tencent.bugly.**

# FOSS/Google disable updates, so R8 can remove all GithubApi methods and Retrofit's
# conditional keep rule no longer matches. Keep the dynamically implemented interface
# to preserve Retrofit.create() casts in any remaining injection/worker entry points.
-keep,allowobfuscation interface remix.myplayer.request.network.GithubApi

# JNI looks up these exact names and the RemoteFile constructor by descriptor.
-keep class remix.myplayer.data.remote.smb.SmbNativeBridge { *; }
-keep class remix.myplayer.data.remote.RemoteFile { public <init>(...); }

# 修复Android5.0 VerifyError
-keepclassmembers class androidx.compose.ui.platform.** { *; }
