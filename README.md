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
   - `MagiskBootPatch.kt` + `assets/magisk_patch.sh`：**“安装”页改为 Magisk 的 boot 修补流程**——选择 boot.img / init_boot.img 用 Magisk 修补并保存到 Download，或直接修补当前 boot 分区并写回（写入前自动备份原 boot 到 Download）。不再有 KernelSU 的 LKM/GKI/下载 OTA 流程。
     - 本机 MTK boot 镜像的 kernel 是原始 zImage，`magiskboot unpack` 会把它误判成 gzip 而报 `invalid gzip header`；因此脚本用 `magiskboot unpack -n` 跳过内核解压，只对 ramdisk 解压、修补、重压缩，再 `magiskboot repack -n` 打包。
     - 高级选项对应 Magisk 自己的修补开关：保留 AVB2.0/dm-verity、保留强制加密、修补 vbmeta 标志、恢复模式安装。
2. **Android 8.1 适配**
   - minSdk 31 → 26；移除 CMake/NDK 原生构建（上游 JNI 由 Kotlin 实现替代）。
   - 为高于 API 27 的调用加版本守卫或兼容实现：`isNavigationBarContrastEnforced`、`PowerManager.isRebootingUserspaceSupported`、`PackageInfo.getLongVersionCode`、`HiddenApiBypass`、`MediaStore.Downloads`、动态取色（`dynamicXxxColorScheme`）、`Transliterator` 拼音、Miuix `RuntimeShader`。
3. **新增“隐藏”页**：查看 Zygisk Next / Zygisk Assistant / Shamiko 状态，Shamiko 白名单开关，DenyList 应用增删（写入 Magisk 策略库），并可从已安装应用中选择加入。
4. 默认关闭管理器自动检查更新（上游更新包不适用于本分支）。
5. 构建工具链：JDK 21、Android SDK 37（`platforms;android-37.0` + `build-tools;37.0.0`）、Gradle 9.7.1、AGP 9.4.1、Kotlin 2.4.20。

## 系统支持与运行要求

> **重要说明：KernelSU 本身是独立的 root 管理器，不需要 Magisk。**
> 它有自己的 root 驱动，把它编进内核并刷入即可自成一套；Magisk 也是另一条独立的 root 路线。两者互不依赖。
>
> **本分支不是 KernelSU 的正常形态**，而是把 KernelSU 的界面“嫁接”到 Magisk 上：
> - 目标设备（MT6580 / Android 8.1 / 内核 3.18.79）装不了官方 KernelSU 管理器（要求 Android 12+），也编不出匹配的 KernelSU 内核（没有板级内核源码），唯一可用的 root 是 Magisk。
> - 所以本分支只是“在只能用 Magisk 的设备上获得 KernelSU 界面”的折中方案，**不是必需品，更像一条绕路**。
> - 如果你的设备能正常使用官方 KernelSU（有匹配内核），或者你本来就只用 Magisk——直接走那条路就好，那才是直路。

> 说明：KernelSU 语境里的“内核”指的是 **KernelSU 这个 root 管理器自己的内核**——即把 **KernelSU 的 root 驱动**编译进去的内核镜像（KernelSU 靠它授予 root）。它是 KernelSU 方案的一部分，**不是 Magisk 的，也不是手机原厂内核的别名**。本分支的 root 管理器是 **Magisk**（root 位于 boot 镜像的 ramdisk 中），因此不需要、也不使用 KernelSU 的内核。

### 本分支实际支持范围

| 项目 | 要求 |
|---|---|
| 系统版本 | **Android 8.1（API 27）及以上**；minSdk 为 26（Android 8.0，未在 8.0 实机测试） |
| Root 管理器 | **Magisk**（官方 Magisk 或 Magisk Alpha 等分支） |
| 架构 | armeabi-v7a / arm64-v8a 均可（本构建不包含自编译原生库） |
| 内核 | **不需要 KernelSU 的内核**（含 KernelSU root 驱动的那个内核镜像）；本分支的 root 由 Magisk 提供，3.18 这类老内核也能用 |

### 关于 KernelSU 官方的“机型适配名单 / 内核适配名单”

- 官方名单（[Unofficially supported devices](https://kernelsu.org/guide/unofficially-supported-devices.html)、KMI 对应表等）针对的是 **KernelSU 的内核（含 KernelSU root 驱动）**：需要把 KernelSU 的 root 驱动编进内核，且内核版本、KMI、板级源码都要匹配。
- 本分支**不加载 KernelSU 的内核**，root 授权和模块由 **Magisk** 负责，因此**官方名单与本分支无关**：名单里没有的机型（例如本项目的 MT6580 / Android 8.1 / 内核 3.18.79 扫描笔）也可以运行本管理器，只要设备已经有 Magisk root。
- 反过来：官方名单里的机型如果只用本管理器，也**不需要**刷入 KernelSU 的内核。

### 在“官方支持名单之外”的机型上怎么运行

1. **先拿到 Magisk root**（二选一）：
   - 设备已 root：直接用。
   - 未 root：解锁 Bootloader，提取本机 `boot.img`，用 Magisk App 修补后刷回（或对 MTK 等设备用相应深刷工具）。此步骤与本管理器无关，风险自负，务必先备份原厂 boot。
2. **安装本管理器 APK**（包名 `me.weishu.kernelsu`）。首次启动时 Magisk 会询问 root 权限，选择允许。
3. 打开管理器：
   - “超级用户”页授予/撤销其他应用的 root（直接写入 Magisk 策略库）。
   - “模块”页启停、卸载、刷入 Magisk 模块（`magisk --install-module`）。
   - “隐藏”页管理 Zygisk Next / Zygisk Assistant / Shamiko 与 DenyList。
4. “安装”页执行的是 **Magisk 的 boot 修补**：选择 boot.img / init_boot.img 修补后保存到 Download，或直接安装（修补当前 boot 分区并写回，写入前自动备份原 boot）。这里**不会**安装 KernelSU 内核（含 KernelSU root 驱动的那个内核镜像）。
5. 需要 Zygisk 模块时，先装 Magisk 自带的 Zygisk 或 Zygisk Next，再装对应模块（如 Shamiko / Zygisk Assistant），按各自说明重启。

只要满足“Android 8.0+ 且有 Magisk root”，名单外机型就能正常使用本管理器；不满足（例如没有可用的 Magisk 方案）则无法使用。

## 下载 APK

不想自己编译的话，直接下发布包：

| 版本 | 说明 | 下载 |
|---|---|---|
| **v3.3.1-magisk.3（最新）** | 修复安装页“空间不足”误报；实机验证「直接安装」可写回 boot | [KernelSU_Magisk_v3.3.1-3.apk](https://github.com/cpdd20251/KernelSU-Magisk-Manager/releases/download/v3.3.1-magisk.3/KernelSU_Magisk_v3.3.1-3.apk) |
| v3.3.1-magisk.2 | 首个发布版：Magisk boot 修补安装页、隐藏方式选择器 | [KernelSU_Magisk_v3.3.1-2.apk](https://github.com/cpdd20251/KernelSU-Magisk-Manager/releases/download/v3.3.1-magisk.2/KernelSU_Magisk_v3.3.1-2.apk) |

- 全部版本见 [Releases](https://github.com/cpdd20251/KernelSU-Magisk-Manager/releases)。
- APK 为 debug 签名，与相邻版本签名相同，可直接覆盖升级。
- 需要设备**已有 Magisk root**，Android **8.0+**；本 APK 不提供 root，也不安装 KernelSU 内核。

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
