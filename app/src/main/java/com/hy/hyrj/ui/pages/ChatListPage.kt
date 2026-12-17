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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hy.hyrj.data.ChatPeer
import com.hy.hyrj.data.ChatService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val avatarColors = listOf(
    Color(0xFF5B8DEF), Color(0xFF34A853), Color(0xFFF29900),
    Color(0xFFEA4335), Color(0xFF9B59B6), Color(0xFF00897B),
)

fun avatarColor(id: String): Color = avatarColors[(id.hashCode() and 0x7fffffff) % avatarColors.size]

private fun timeLabel(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

/** 会话列表：局域网发现的设备 + 最近消息。 */
@Composable
fun ChatListPage(onOpenPeer: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    LaunchedEffect(Unit) { service.start() }
    val peers by service.peers.collectAsState()
    val messages by service.messages.collectAsState()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("聊天", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Text("在线 ${peers.count { it.online }}", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        if (peers.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在搜索局域网设备…\n同一 Wi-Fi 下的对方设备会自动出现",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(peers.sortedByDescending { it.lastSeen }) { p ->
                    PeerRow(p, lastMessage(service, messages, p.id), onClick = { onOpenPeer(p.id) })
                }
            }
        }
    }
}

private fun lastMessage(service: ChatService, all: Map<String, List<com.hy.hyrj.data.ChatMessage>>, peerId: String) =
    all[peerId]?.lastOrNull()

@Composable
private fun PeerRow(peer: ChatPeer, last: com.hy.hyrj.data.ChatMessage?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PeerAvatar(peer.id, peer.name, size = 46.dp, corner = 15.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(peer.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(8.dp).clip(CircleShape)
                        .background(if (peer.online) Color(0xFF3FBF6A) else Color(0xFF9AA0A6)),
                )
            }
            Text(
                last?.text ?: "点击开始聊天",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (last != null) {
            Text(timeLabel(last.ts), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
