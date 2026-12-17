package com.hy.hyrj.ui.pages

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.window.Dialog
import com.hy.hyrj.data.ChatMessage
import com.hy.hyrj.data.ChatService
import com.hy.hyrj.data.Friend
import com.hy.hyrj.data.FriendStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fmtTime(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

/** 文件页：文件分享记录（我发送的 / 收到的）+ 选文件分享给好友。 */
@Composable
fun FilesPage() {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    val all by service.messages.collectAsState()
    val friends by FriendStore.friends.collectAsState()
    val peers by service.peers.collectAsState()
    val scope = rememberCoroutineScope()

    var pendingFile by remember { mutableStateOf<File?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var shared by remember { mutableStateOf(com.hy.hyrj.data.ShareStore.load(ctx)) }

    fun download(m: ChatMessage) {
        val url = m.url ?: return
        if (downloading != null) return
        downloading = m.id
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(ctx.filesDir, "chat/download").apply { mkdirs() }
                    val out = File(dir, m.fileName ?: "file")
                    (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000; readTimeout = 60000
                    }.inputStream.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                    out.absolutePath
                }.getOrNull()
            }
            downloading = null
            if (saved != null) service.setLocalPath(m.peerId, m.id, saved)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    val name = runCatching {
                        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
                        }
                    }.getOrNull() ?: "file"
                    val dir = File(ctx.filesDir, "chat/share").apply { mkdirs() }
                    val out = File(dir, name)
                    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
                        out.outputStream().use { ins.copyTo(it) }
                    }
                    out
                }.getOrNull()
            } ?: return@launch
            pendingFile = f
        }
    }

    // 所有文件消息（按时间倒序）
    val files = all.values.flatten().filter { it.isFile && !it.recalled }.sortedByDescending { it.ts }
    val peerNames = peers.associate { it.id to it.name } + friends.associate { it.id to it.name }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("文件分享", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { picker.launch(arrayOf("*/*")) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text("分享文件", fontSize = 12.sp, color = Color.White,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("选择好友和文件，按源文件位置直接发送", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (shared.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)) {
                    Text("已公开文件（${shared.size}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text("分享记录", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(shared, key = { "sh-" + it.path }) { sf ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(sf.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${sf.size / 1024} KB · ${fmtTime(sf.at)} · 分享给 ${sf.to.size} 位好友",
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("删除记录", fontSize = 11.sp, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clickable {
                            shared = com.hy.hyrj.data.ShareStore.remove(ctx, sf.path)
                        }.padding(start = 8.dp))
                }
            }
        }
        item {
            Text("收到的文件 / 文件消息", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        if (files.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
                    Text("还没有分享过的文件", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(files, key = { it.id }) { m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(m.fileName ?: "file", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${if (m.mine) "发给 ${peerNames[m.peerId] ?: "好友"}" else "来自 ${peerNames[m.peerId] ?: "好友"}"}" +
                                    " · ${m.fileSize / 1024} KB · ${fmtTime(m.ts)}",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        m.localPath != null -> Text("已保存", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary)
                        downloading == m.id -> Text("下载中…", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Box(
                            Modifier.size(34.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { download(m) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = "下载",
                                tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(96.dp)) }
    }

    // 选好友 → 分享
    val pf = pendingFile
    if (pf != null) {
        Dialog(onDismissRequest = { pendingFile = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("分享「${pf.name}」给…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                if (friends.isEmpty() && peers.isEmpty()) {
                    Text("还没有好友，先去好友页配对", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    (friends.map { it.id to it.name } + peers.filter { p -> friends.none { it.id == p.id } }
                        .map { it.id to "${it.name}（附近）" }).forEach { (id, name) ->
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val p = peers.firstOrNull { it.id == id } ?: return@clickable
                                    if (service.sendShare(p, pf)) {
                                        shared = com.hy.hyrj.data.ShareStore.record(
                                            ctx, pf.absolutePath, pf.name, pf.length(), p.id
                                        )
                                    }
                                    pendingFile = null
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                        ) {
                            Text(name, fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Text("取消", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { pendingFile = null }.padding(vertical = 8.dp))
            }
        }
    }
}
