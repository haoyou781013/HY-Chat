# HY聊天室（HY-RJ）

局域网 / 跨网聊天 Android 应用，Kotlin + Jetpack Compose 原生实现（已去 Flutter）。

- 包名：`com.hy.hyrj`（minSdk 28 / targetSdk 36）
- 当前版本：0.1.1（versionCode 2002）
- 仓库：GitHub [`haoyou781013/HY-Chat`](https://github.com/haoyou781013/HY-Chat)

## 功能

- **局域网聊天**：UDP 组播发现 + 直连；同网内不依赖服务器
- **跨网**：MQTT 公共中继兜底（断网重连后自动恢复）
- **消息可靠**：ACK 回执 / 超时重发 / 失败标记 / 离线队列（对方上线补发）/ 未读计数
- **加密**：X25519 身份（Ed25519 签名）；X25519 协商 → HKDF-SHA256 → AES-256-GCM
- **文件传输**：HTTP 分享服务 / 局域网 TCP（仅好友）/ 蓝牙低带宽兜底（行协议分块）
- **屏幕分享**：WebRTC + MediaProjection 前台服务
- **其它**：通知直达会话、头像同步、好友列表/发现、玻璃胶囊底栏 UI（与 HY文件管理 同风格）

## 构建

需要 JDK 17、Android SDK 36。

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

## 目录

- `app/src/main/java/com/hy/hyrj/data/` —— 聊天/加密/MQTT/蓝牙/文件分享/WebRTC 逻辑（`ChatService`、`CryptoService`、`MqttRelay`、`BtChatService`、`ShareServer`、`WebRtcService`、`ScreenStreamService` 等）
- `app/src/main/java/com/hy/hyrj/ui/` —— Compose 页面（`ChatShell`、会话列表/聊天室/好友/文件/屏幕/设置、主题）
- `app/src/main/java/com/hy/hyrj/` —— `MainActivity`、`ChatFgs`、`ScreenFgs`（前台服务）
