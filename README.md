# KernelSU Magisk Manager（非官方分支）

> **Unofficial fork / 非官方分支。** This is not an official KernelSU release and is not affiliated with the KernelSU authors.

本项目是 [KernelSU](https://github.com/tiann/KernelSU) 管理器的**非官方分支**，基于上游 **v3.3.1**（commit `c1cd3e25`），把管理器后端改为 **Magisk**，并降级适配到 **Android 8.1（API 27，armeabi-v7a）**。

## 原作者与许可 / Attribution & License

- 原项目：**KernelSU** — <https://github.com/tiann/KernelSU>
- 原作者：**tiann（天真的小黄）** 及 KernelSU 贡献者，Copyright (C) 2022-2026
- 本分支修改：Copyright (C) 2026 cpdd20251
- 许可证：**GNU GPL-3.0**（与上游一致，完整文本见 [LICENSE](LICENSE)）

本分支同样以 **GPL-3.0** 发布。再分发、修改或以二进制形式发布时，请保留上述原作者署名、本许可文本，并公开对应源码。

## 本分支改了什么

1. **后端改为 Magisk**（不再依赖 KernelSU 内核驱动）
   - `Natives.kt`：JNI 接口改为 Kotlin + Magisk 实现（`magisk --sqlite` 读写超级用户策略库）。
   - `KsuCli.kt`：模块列表/启停/卸载/刷入/action 改为 Magisk 实现（`magisk --install-module`、`/data/adb/modules` 目录操作）。
2. **Android 8.1 适配**
   - minSdk 31 → 26；移除 CMake/NDK 原生构建（上游 JNI 由 Kotlin 实现替代）。
   - 为高于 API 27 的调用加版本守卫或兼容实现：`isNavigationBarContrastEnforced`、`PowerManager.isRebootingUserspaceSupported`、`PackageInfo.getLongVersionCode`、`HiddenApiBypass`、`MediaStore.Downloads`、动态取色（`dynamicXxxColorScheme`）、`Transliterator` 拼音、Miuix `RuntimeShader`。
3. **新增“隐藏”页**：查看 Zygisk Next / Zygisk Assistant / Shamiko 状态，Shamiko 白名单开关，DenyList 应用增删（写入 Magisk 策略库），并可从已安装应用中选择加入。
4. 默认关闭管理器自动检查更新（上游更新包不适用于本分支）。
5. 构建工具链：JDK 21、Android SDK 37（`platforms;android-37.0` + `build-tools;37.0.0`）、Gradle 9.7.1、AGP 9.4.1、Kotlin 2.4.20。

## 限制

- 需要设备已通过 **Magisk** 获取 root；`su` 授权由 Magisk 提供。
- 上游的内核专属页面（安装/更新内核、boot-patch、ksud feature/profile 等）在此后端下不可用，仅保留界面。
- 本分支管理器**不兼容官方 KernelSU 内核**，只适用于 Magisk 环境。

## 构建

```bash
export JAVA_HOME=/path/to/jdk21
export ANDROID_HOME=/path/to/android-sdk   # 需要 platforms;android-37.0 与 build-tools;37.0.0
cd manager
./gradlew assembleDebug
```

产物位于 `manager/app/build/outputs/apk/debug/`。

## 第三方组件

见 [NOTICE.md](NOTICE.md)。

## 声明

非官方分支，与 KernelSU 原作者无关。请勿将本分支的问题反馈给上游作者；本仓库的使用问题请在本仓库提 issue。
