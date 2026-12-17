package com.hy.hyrj.ui.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hy.hyrj.data.ChatPeer
import com.hy.hyrj.data.ChatService
import com.hy.hyrj.data.Friend
import com.hy.hyrj.data.FriendStore

/**
 * 好友页（对齐 Flutter 版结构）：
 * 顶栏（标题 + 我的指纹/蓝牙/手动添加入口）、胶囊切换（好友列表 / 发现好友）、
 * 已配对列表与附近在线设备。指纹/蓝牙/加密待 CryptoService 迁移后接入。
 */
@Composable
fun FriendsPage(onOpenChat: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    LaunchedEffect(Unit) { FriendStore.load(ctx); service.start() }
    val peers by service.peers.collectAsState()
    val friends by FriendStore.friends.collectAsState()

    var segment by rememberSaveable { mutableIntStateOf(0) }
    var showFp by remember { androidx.compose.runtime.mutableStateOf(false) }
    var detail by remember { androidx.compose.runtime.mutableStateOf<Friend?>(null) }
    var showBt by remember { androidx.compose.runtime.mutableStateOf(false) }
    var showIp by remember { androidx.compose.runtime.mutableStateOf(false) }
    val nearby = peers.filter { !FriendStore.isFriend(it.id) && it.online }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        // 顶栏
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("好友", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            HeadIcon(Icons.Outlined.Fingerprint, "我的指纹") { showFp = true }
            HeadIcon(Icons.Outlined.Bluetooth, "蓝牙添加") { showBt = true }
            HeadIcon(Icons.Outlined.AddLink, "手动添加（IP）") { showIp = true }
        }
        Spacer(Modifier.height(10.dp))
        SegmentToggle(segment, friends.size, nearby.size) { segment = it }
        Spacer(Modifier.height(12.dp))

        val dt = detail
        if (dt != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { detail = null },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        detail = null
                        onOpenChat(dt.id)
                    }) { Text("发消息") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        FriendStore.remove(dt.id); detail = null
                    }) { Text("删除好友", color = MaterialTheme.colorScheme.error) }
                },
                title = { Text(dt.name) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("设备 ID：${dt.id}", fontSize = 12.sp)
                        Text("公钥指纹：${dt.fingerprint.ifBlank { "未验证" }}", fontSize = 12.sp)
                        Text("公钥：${dt.publicKey.take(24)}…", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("签名公钥：${dt.signPublicKey.take(24)}…", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
        }

        if (showIp) {
            androidx.compose.runtime.mutableStateOf("").let { ipState ->
                val ip = ipState.value
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { showIp = false },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            if (ip.isNotBlank()) service.sendHelloTo(ip.trim())
                            showIp = false
                        }) { Text("添加") }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { showIp = false }) { Text("取消") }
                    },
                    title = { Text("手动添加（IP）") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("输入对方设备的局域网 IP（我方会发一条单播 hello 发现它）",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                if (ip.isEmpty()) Text("例如 192.168.1.23",
                                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                androidx.compose.foundation.text.BasicTextField(
                                    value = ip, onValueChange = { ipState.value = it },
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    },
                )
            }
        }

        if (showBt) {
            val btDevices = remember {
                com.hy.hyrj.data.BtChatService.paired(ctx)
            }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showBt = false },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { showBt = false }) { Text("关闭") } },
                title = { Text("蓝牙添加") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!com.hy.hyrj.data.BtChatService.hasPermission(ctx)) {
                            Text("未授予蓝牙权限：请到「设置 → 连接」授权",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (btDevices.isEmpty()) {
                            Text("没有已配对的设备（请先在系统蓝牙设置里配对）",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            btDevices.forEach { (addr, name) ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            showBt = false
                                            val app = ctx.applicationContext
                                            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                                val r = com.hy.hyrj.data.BtChatService.connect(app, addr)
                                                if (!r.first) android.util.Log.w("HyBt", "connect fail: ${r.second}")
                                            }
                                        }
                                        .padding(vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                                        Text(addr, fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }

        if (showFp) {
            val fp = remember { com.hy.hyrj.data.CryptoService.identity(ctx).fingerprint }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showFp = false },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { showFp = false }) {
                        Text("关闭")
                    }
                },
                title = { Text("我的指纹") },
                text = {
                    androidx.compose.foundation.layout.Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val grouped = fp.chunked(2).joinToString(" ")
                        Text(
                            grouped,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                        Text(
                            "对方应看到同样的指纹；不一致说明公钥被替换。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }

        AnimatedContent(
            targetState = segment,
            transitionSpec = {
                (fadeIn() + slideInHorizontally { it / 12 }) togetherWith
                        (fadeOut() + slideOutHorizontally { -it / 12 })
            },
            label = "friends-segment",
        ) { seg ->
            if (seg == 0) {
                FriendsSection(friends, onOpenChat, onOpenDetail = { detail = it })
            } else {
                DiscoverySection(nearby)
            }
        }
    }
}

@Composable
private fun HeadIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = desc, tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SegmentToggle(selected: Int, friendCount: Int, nearbyCount: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SegmentItem("好友列表 $friendCount", selected == 0, Modifier.weight(1f)) { onSelect(0) }
        SegmentItem("发现好友 $nearbyCount", selected == 1, Modifier.weight(1f)) { onSelect(1) }
    }
}

@Composable
private fun SegmentItem(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(38.dp).clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surface
                else Color.Transparent
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FriendsSection(
    friends: List<Friend>, onOpenChat: (String) -> Unit,
    onOpenDetail: (Friend) -> Unit = {},
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (friends.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("还没有好友。\n切到「发现好友」，双方核对指纹后即可配对与加密聊天。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        } else {
            items(friends, key = { it.id }) { f ->
                FriendRow(f,
                    onOpen = { onOpenDetail(f) },
                    onDelete = { FriendStore.remove(f.id) })
            }
        }
        item { Spacer(Modifier.height(96.dp)) }
    }
}

@Composable
private fun DiscoverySection(nearby: List<ChatPeer>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (nearby.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("附近没有在线设备\n同一 Wi-Fi 下的设备会自动出现",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        } else {
            items(nearby, key = { it.id }) { p ->
                PeerAddRow(p, onAdd = {
                    FriendStore.add(
                        Friend(
                            id = p.id, name = p.name,
                            publicKey = p.publicKey.orEmpty(),
                            fingerprint = p.fingerprint.orEmpty(),
                            signPublicKey = p.signPublicKey.orEmpty(),
                            addedAt = System.currentTimeMillis(),
                        )
                    )
                })
            }
        }
        item { Spacer(Modifier.height(96.dp)) }
    }
}

@Composable
private fun FriendRow(f: Friend, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onOpen() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(f.id, f.name, size = 44.dp, corner = 14.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(f.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (f.fingerprint.isBlank()) "未验证指纹" else "指纹 ${f.fingerprint.take(16)}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.clickable { onDelete() })
    }
}

@Composable
private fun PeerAddRow(p: ChatPeer, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(p.id, p.name, size = 44.dp, corner = 14.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("在线 · ${p.ip}", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable { onAdd() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, contentDescription = "加好友",
                tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Avatar(id: String, name: String) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(avatarColor(id)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = Color.White,
            fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
