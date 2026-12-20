# R8 保持开启（裁剪、内联、资源压缩），只关掉重命名。
#
# 关掉混淆之后类名方法名保持原样，崩溃堆栈不用 mapping 也能读，
# 代价是 dex 比混淆版大一些（混淆会把 me.rerere.rikkahub.xxx 压成 a.b.c）。
#
# 不要在这里加 -dontoptimize 或 -dontshrink：那两个会连带关掉 R8 的裁剪，
# 包体积和产物结构就跟 3.4.0 不一样了。
-dontobfuscate

# 虚拟屏：Shizuku.newProcess 是反射调的私有方法；VscreenServerMain 是 app_process 按类名起的入口
-keep class rikka.shizuku.Shizuku { *; }
-keep class me.rerere.rikkahub.shizuku.** { *; }
-keep class me.rerere.rikkahub.data.vscreen.** { *; }
