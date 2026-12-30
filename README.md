# Scene 迷你监视器改造版（非官方）

从 [helloklf/vtools](https://github.com/helloklf/vtools) 的 `scene5` 分支（Scene 5.0.0 Alpha，GPL-3.0）改的。只动了迷你悬浮监视器这一块，其他功能保持原样。个人自用向，不是 Scene 官方版本。

已编译好的 APK 在 [Releases](https://github.com/15672514769/scene-mini-monitor/releases/latest) 里下载。

## 改了什么

- 迷你监视器换成新版那种胶囊样式：CPU 八个核心的负载柱 + 大核频率、GPU 占用柱和百分比、FPS、电池功率（W）。图标和布局照新版还原。
- 修 GPU 占用一直是 0：`GpuUtils` 改成多节点探测，兼容 `66`、`66%`、`62 87`（busy/total 两个数）几种输出，读到 0 或越界就换下一个候选节点。
- 修功率单位放大了 1000 倍的问题（`CURRENT_NOW` 是 µA），以及充放电正负号反了的问题。
- 第三列固定显示 FPS，不再和内存占用百分比轮换。
- 息屏不再销毁悬浮窗，只暂停刷新，亮屏立刻恢复。
- root 保活：一个 shell 守护脚本持续把进程的 `oom_score_adj` 写回 -1000（系统重算 adj 会覆盖它）；进程被冻结就发 SIGCONT；进程被杀后 1 秒左右通过前台服务拉起。另外设置 Doze 白名单、后台运行权限和待机桶。
- 「杂项设置」里加了「不在最近任务中显示」开关（默认开），只影响最近任务卡片，不影响保活。
- 软件图标按原图标重画了一版（蓝底渐变 + 扣子高光）。

## 已知限制

- 只在作者自用的平板上实测过，其他机型没测。GPU 节点不同可能读不到占用，遇到的话欢迎贴一下 `/sys/class/kgsl/kgsl-3d0/` 里的节点信息提 Issue。
- 保活需要 root（Magisk / KernelSU 均可）。没有 root 时能当普通悬浮窗用，息屏后能不能活看系统。
- 用的是 debug 签名，和官方版不一致，安装前要先卸载官方 Scene（会清数据）。
- 为了去掉 native 库依赖（免装 NDK/CMake），`SceneJNI` 改成用 Kotlin 直接读文件，依赖 JNI 的功能可能和原版有差别。
- 最近任务里隐藏只在作者自用的系统上验证过，其他系统不确定。

## 构建

- JDK 17、Gradle 7.6（wrapper 已配好）、Android SDK：compileSdk 33、build-tools 34.0.0。
- 工程路径不要带中文，旧版 AIDL 工具在中文路径下会报编码错误。
- 没有 `local.properties` 时自己写一行 `sdk.dir=...`，或用 Android Studio 打开一次。
- `./gradlew :app:assembleDebug`。第一次构建要联网拉依赖（仓库配的是 aliyun 镜像 + google + mavenCentral + jitpack）。
- 相对原工程升级了 AGP / Gradle / Kotlin / compileSdk，`minSdk 23`、`targetSdk 29` 没动。

## License

GPL-3.0，沿用原工程。版权归原作者 helloklf 及贡献者。

悬浮窗里四个小图标（`ic_cpu`、`ic_gpu`、`ic_frame`、`ic_battery`）来自官方 APK，只用于还原界面样式，版权归原作者；新版闭源部分没有使用其代码，只参考了布局和绘制效果。
