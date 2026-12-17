# HYLinux 功能调研（排除 Droidspaces）

> 2026-12-14 · 目标：root 权限下在 Android 上运行完整 Linux 桌面；
> 约束：本地构建（容器为 ARM64，无法编 x86_64 宿主 NDK 工具链）、不采用 Droidspaces。

## 一、结论先行：推荐组合

```
运行时   chroot（root + KernelSU）           —— 简单、Anland 官方支持
显示     Anland 5.x（Wayland dmabuf 直出）    —— 不经过 VNC/X11 中转
桌面     KDE Plasma (KWin) 或 GNOME (Mutter) —— 需 Anland 补丁后端
GPU      Turnip + Zink（Adreno）/ VirGL（Mali）/ llvmpipe（兜底）
音频     Anland 音频链路（5.x PulseAudio / 6.x awl_audio）
输入     Anland 转发（触摸/键盘/鼠标/剪贴板/IME）
网络     共享宿主网络（chroot 默认）
汉化     locale-gen zh_CN.UTF-8 + fonts-noto-cjk + fcitx5 + GNOME/KDE 中文包
```

## 二、模块矩阵

### 1. 运行时（Container Runtime）

| 方案 | root | 特点 | 与我们（排除 Droidspaces） |
|---|---|---|---|
| **chroot** | ✅ | 简单、Anland 官方支持（bind socket + GPU 节点） | **推荐** |
| PRoot | ❌ | 用户态、性能差 | 备选（无 root 设备） |
| LXC | ✅ | 需要内核 LXC 支持、Android 上配置重 | 不推荐 |
| Droidspaces | ✅ | 能力最强（systemd/网络隔离） | **排除** |
| fluxlinux / uburoot / chroot-distro | ✅ | chroot 管理 App/脚本参考 | 架构参考 |

关键参考：`superturtlee/anland`（chroot 指南）、`ravindu644/Ubuntu-Chroot`。

### 2. 显示（Wayland 直出 / X11）

| 方案 | 原理 | 延迟 | 结论 |
|---|---|---|---|
| **Anland 5.x** | 补丁合成器渲染到 **dmabuf** → Android Consumer（SurfaceControl）显示；`/run/display.sock` broker | 接近原生 | **推荐** |
| Anland 6.x | stock 合成器 + waylandbridge，**每窗口一个 Android 窗口**；binder 传 fd | 接近原生 | 更新，但对 chroot 的成熟度低于 5.x |
| Termux:X11（Xlorie） | X11 server 在 App 内，EGL 直出 | 低 | 备选（X11 生态，不需要补丁合成器） |
| LinuxHub HuskWD | 自研 Wayland 直连 | 低 | 参考实现（不采用其运行时） |
| VNC | 帧缓冲网络传输 | 高 | 兜底/远程 |

Anland 官方 chroot 部署（实测路径）：
```sh
# Android 端：anland-v5.apk + anland-daemon（Magisk 模块）
# chroot 端：
mkdir -p $CHROOT_ROOT/run
touch $CHROOT_ROOT/run/display.sock
mount --bind /data/local/tmp/display_daemon.sock $CHROOT_ROOT/run/display.sock
# GPU 节点：/dev/dri/renderD128、/dev/kgsl-3d0（Adreno）
# 启动：
ANLAND=1 ANLAND_SOCKET=/run/display.sock ANLAND_DRM_DEVICE=/dev/dri/renderD128 ./startup.sh
```

### 3. 输入 / 剪贴板 / IME

- Anland 负责：触摸、键盘、鼠标、剪贴板（V3 双向）、软键盘 IME 转发。
- 参考：`anland_settings_guide`（输入/显示/连接/音频配置项）。

### 4. 音频

| 方案 | 说明 |
|---|---|
| Anland 5.x PulseAudio 链路 | producer 通过 PipeWire/Pulse 接入 Anland 音频 |
| Anland 6.x `awl_audio` | Bionic AAudio 直连 App Activity（不再捆绑 PulseAudio） |
| Droidspaces 式 PulseAudio over TCP | 排除（Droidspaces）；但 PulseAudio socket bind 思路可参考 |
| 纯 AAudio 桥（自研） | 工作量中等，需要 native（本地构建受限） |

### 5. GPU 加速

| 方案 | GPU | 实现 |
|---|---|---|
| **Turnip + Zink** | 高通 Adreno | Mesa for Android Container（`lfdevs/mesa-for-android-container`）；`MESA_LOADER_DRIVER_OVERRIDE=kgsl` |
| VirGL | Mali/PowerVR | Termux 侧 virgl server |
| llvmpipe | 所有 | 软件渲染兜底 |
| KGSL 直通 | Adreno | `droidspaces-lkm` 思路（内核模块；我们不用） |

### 6. 网络

- chroot 共享 Android 网络命名空间：**无需配置**，域名解析用宿主 DNS（写 `/etc/resolv.conf`）。
- 需要隔离时再考虑 namespace/NAT（内核要求高，暂不做）。

### 7. 桌面环境

| 桌面 | Anland 后端 | 资源 | 结论 |
|---|---|---|---|
| KDE Plasma (KWin) | 主支持 | 中高 | 推荐（Anland 后端最完整） |
| GNOME (Mutter) | 支持 | 高 | 可选 |
| XFCE | 通过 X11/XWayland | 低 | Termux:X11 路线时推荐 |
| Phosh | LinuxHub/NativOS 用 | 中 | 参考 |

### 8. 汉化 / 输入法

```sh
apt install locales language-pack-zh-hans fonts-noto-cjk fcitx5 fcitx5-chinese-addons
echo "zh_CN.UTF-8 UTF-8" >> /etc/locale.gen && locale-gen
update-locale LANG=zh_CN.UTF-8
# fcitx5 自启动：~/.config/autostart 或桌面会话启动脚本
```

参考：LinuxHub `CHINESE` 组件（默认选中）、`zh_CN-translations.tar`。

### 9. 系统集成

| 能力 | 方案 |
|---|---|
| 文件共享 | bind mount `/storage/emulated/0` → 容器内 `/mnt/sdcard` |
| 剪贴板 | Anland（V3 双向） |
| 通知 | 容器内 notify-send → Android 通知（Anland/自研桥） |
| 硬件（相机/传感器） | 内核共享设备节点（Anland/SELinux 策略） |

## 三、本地构建约束与对策

| 问题 | 对策 |
|---|---|
| 容器 ARM64 无法编 NDK（x86_64 宿主工具链） | **UI/引擎层用纯 Kotlin**；native 需求（dmabuf/AAudio 桥）交给 **Anland 等外部 APK/模块**，我们不重复实现 |
| Anland Consumer 是独立 APK | 先 **依赖安装** Anland APK；后续可研究其源码（GPL-3.0）复用 consumer |
| 桌面/rootfs 镜像大 | 使用 chroot 镜像脚本（`Ubuntu-Chroot`、`Anland rootfs builder`），或按需解压 |

## 四、实施路线

| 阶段 | 内容 | 依赖 |
|---|---|---|
| P0 | chroot 运行时（rootfs 部署、挂载、终端） | KernelSU root |
| P1 | Anland + chroot 显示（补丁合成器 + socket/GPU bind） | Anland apk/daemon |
| P2 | 桌面镜像（KDE/XFCE + 中文 + Turnip） | rootfs 构建脚本 |
| P3 | UI 集成（HYLinux 桌面页启动/停止/切显示后端） | P0-P2 |
| P4 | 音频/通知/文件共享打通 | Anland/自研桥 |

## 五、风险与待验证

1. **Anland 5.x 与最新 Android（16）兼容性**：需真机验证（daemon/bind/SELinux）。
2. **KernelSU 下 Anland daemon 模块安装**（Magisk 模块格式兼容性）。
3. **Mali 设备**：VirGL/PanVK 路线成熟度低于 Adreno。
4. **本地构建限制**：所有 native 部分必须外置（Anland/Termux 组件），我们只做 Kotlin 编排 + UI。
5. **rootfs 体积**（1-5GB）与首启时间。

## 六、参考仓库

- [Anland（显示协议，chroot 支持）](https://github.com/superturtlee/anland)
- [Anland 中文部署指南](https://github.com/SuperTurtleDev/anland/blob/legacy/doc/UserManual/anland_guide_zh.md)
- [Anland: Termux](https://github.com/lfdevs/anland-termux)
- [Mesa for Android Container](https://github.com/lfdevs/mesa-for-android-container)
- [Ubuntu-Chroot](https://github.com/ravindu644/Ubuntu-Chroot)
- [fluxlinux（chroot + 内置 X11 参考）](https://github.com/abhay-byte/fluxlinux)
- [LinuxHub（Husk/HuskWD 架构参考，不采用 Droidspaces）](https://github.com/xishanp/Linuxhub)
