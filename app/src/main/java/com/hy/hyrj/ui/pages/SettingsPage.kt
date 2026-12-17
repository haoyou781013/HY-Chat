package com.hy.hyrj.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hy.hyrj.data.ChatService
import com.hy.hyrj.data.CryptoService
import com.hy.hyrj.data.Notify

/** 设置页骨架（对齐原版分块）：资料 / 通知 / 关于。 */
@Composable
fun SettingsPage() {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    LaunchedEffect(Unit) { service.start() }
    val identity = remember { CryptoService.identity(ctx) }
    var notifyOn by remember { mutableStateOf(Notify.isEnabled()) }
    var hideRecents by remember { mutableStateOf(com.hy.hyrj.data.UiPrefs.hideRecents(ctx)) }
    var keepAlive by remember { mutableStateOf(com.hy.hyrj.data.UiPrefs.keepAlive(ctx)) }
    var editProfile by remember { mutableStateOf(false) }
    var showConn by remember { mutableStateOf(false) }
    var showStorage by remember { mutableStateOf(false) }
    var mqttOn by remember { mutableStateOf(com.hy.hyrj.data.MqttRelay.isEnabled()) }
    val mqttState by com.hy.hyrj.data.MqttRelay.state.collectAsState()
    var name by remember { mutableStateOf(service.localName) }
    var signature by remember { mutableStateOf(service.localSignature) }
    var avatarTick by remember { mutableStateOf(0) }
    val avatarPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching
                com.hy.hyrj.data.AvatarStore.setLocal(ctx, bytes)
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) {
                avatarTick++
                service.announce()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("设置", fontSize = 24.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground)

        // 我的资料
        SettingCard {
            Row(
                Modifier.fillMaxWidth().clickable { editProfile = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.clickable {
                        avatarPicker.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                            )
                        )
                    },
                ) {
                    LocalAvatar(service.localName, avatarTick, size = 52.dp, corner = 17.dp)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(service.localName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        service.localSignature.ifBlank { "点击编辑昵称与个性签名" },
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("编辑", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Column {
                    Text("我的指纹", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(identity.fingerprint.chunked(2).joinToString(" "),
                        fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary)
                    Text("设备 ID ${service.localId.take(13)}…", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 通知
        SettingCard {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("消息通知", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text("收到新消息时提醒", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = notifyOn, onCheckedChange = {
                    notifyOn = it
                    Notify.setEnabled(ctx, it)
                })
            }
        }

        // 后台与隐私
        SettingCard {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("隐藏最近任务", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("最近任务列表里隐藏本应用画面", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = hideRecents, onCheckedChange = {
                        hideRecents = it
                        com.hy.hyrj.data.UiPrefs.setHideRecents(ctx, it)
                        applyHideRecents(ctx, it)
                    })
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("后台常驻", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("前台服务保持收发（耗电略增）", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = keepAlive, onCheckedChange = {
                        keepAlive = it
                        com.hy.hyrj.data.UiPrefs.setKeepAlive(ctx, it)
                        if (it) runCatching {
                            ctx.startForegroundService(android.content.Intent(ctx, com.hy.hyrj.ChatFgs::class.java))
                        } else runCatching { ctx.stopService(android.content.Intent(ctx, com.hy.hyrj.ChatFgs::class.java)) }
                    })
                }
            }
        }

        // 连接（局域网 / MQTT / 蓝牙）
        SettingCard {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().clickable { showConn = true }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("连接", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("局域网 · MQTT 跨网中继 · 蓝牙兜底", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 存储管理
        SettingCard {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().clickable { showStorage = true }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("存储管理", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text("会话消息 / 分享文件 / 下载文件", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 关于
        SettingCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("关于", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                Text("HY聊天室 0.1.1（原生 Compose 版）", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("局域网直连 · X25519+AES-GCM 端到端加密", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(100.dp))
    }

    if (showConn) ConnDialog { showConn = false }
    if (showStorage) StorageDialog { showStorage = false }

    if (editProfile) {
        AlertDialog(
            onDismissRequest = { editProfile = false },
            confirmButton = {
                TextButton(onClick = {
                    service.setProfile(name, signature)
                    editProfile = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editProfile = false }) { Text("取消") }
            },
            title = { Text("编辑资料") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("昵称", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    EditBox(name) { name = it }
                    Text("个性签名", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    EditBox(signature) { signature = it }
                }
            },
        )
    }
}

@Composable
private fun EditBox(value: String, onChange: (String) -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = androidx.compose.ui.text.TextStyle(
                color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) { content() }
}

@Composable
private fun ConnDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val mqttState by com.hy.hyrj.data.MqttRelay.state.collectAsState()
    var mqttOn by remember { mutableStateOf(com.hy.hyrj.data.MqttRelay.isEnabled()) }
    var btOn by remember { mutableStateOf(com.hy.hyrj.data.UiPrefs.btListen(ctx)) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } },
        title = { Text("连接") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("局域网聊天", fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("UDP 组播 224.0.0.167:53317", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("运行中", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MQTT 跨网中继", fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text("$mqttState · 对方离线/跨网时经公共 broker 投递密文",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = mqttOn, onCheckedChange = {
                        mqttOn = it
                        com.hy.hyrj.data.MqttRelay.setEnabled(ctx, it)
                    })
                }
                TextButton(onClick = { com.hy.hyrj.data.MqttRelay.reconnect() }) {
                    Text("重新连接")
                }
                // 蓝牙兜底
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("蓝牙兜底（已配对设备）", fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            if (com.hy.hyrj.data.BtChatService.isEnabled(ctx))
                                (if (com.hy.hyrj.data.BtChatService.hasPermission(ctx)) "已授权 · 可监听/连接"
                                else "未授权蓝牙权限")
                            else "蓝牙未开启",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = btOn, onCheckedChange = {
                        btOn = it
                        com.hy.hyrj.data.UiPrefs.setBtListen(ctx, it)
                        if (it) com.hy.hyrj.data.BtChatService.startServer(ctx)
                        else com.hy.hyrj.data.BtChatService.stopServer()
                    })
                }
                val btPerm = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
                ) { if (com.hy.hyrj.data.BtChatService.hasPermission(ctx)) {
                        com.hy.hyrj.data.BtChatService.startServer(ctx)
                    }
                }
                if (!com.hy.hyrj.data.BtChatService.hasPermission(ctx)) {
                    TextButton(onClick = {
                        val perms = if (android.os.Build.VERSION.SDK_INT >= 31) arrayOf(
                            android.Manifest.permission.BLUETOOTH_CONNECT,
                            android.Manifest.permission.BLUETOOTH_SCAN,
                        ) else arrayOf(
                            android.Manifest.permission.BLUETOOTH,
                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                        )
                        btPerm.launch(perms)
                    }) { Text("授权蓝牙") }
                }
            }
        },
    )
}

@Composable
private fun StorageDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var size by remember { mutableStateOf(0L) }
    var cleared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        size = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            fun dirSize(f: java.io.File): Long =
                if (f.isDirectory) (f.listFiles()?.sumOf { dirSize(it) } ?: 0L) else f.length()
            dirSize(java.io.File(ctx.filesDir, "chat"))
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = {
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    val chat = java.io.File(ctx.filesDir, "chat")
                    java.io.File(chat, "share").deleteRecursively()
                    java.io.File(chat, "download").deleteRecursively()
                    java.io.File(chat, "messages.json").delete()
                }
                cleared = true
                size = 0
            }) { Text("清理分享/下载/消息") }
        },
        title = { Text("存储管理") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("chat 目录：${size / 1024} KB", fontSize = 13.sp)
                Text(
                    if (cleared) "已清理。好友/身份/设置保留。"
                    else "清理会删除分享文件、下载文件与会话消息（好友与身份保留）。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

private fun applyHideRecents(ctx: android.content.Context, hide: Boolean) {
    var c = ctx
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) {
            if (hide) c.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else c.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            return
        }
        c = c.baseContext
    }
}
