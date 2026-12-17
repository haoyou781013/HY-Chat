package com.hy.hyrj.ui.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.hy.hyrj.data.ChatMessage
import com.hy.hyrj.data.ChatService
import com.hy.hyrj.ui.theme.RjTheme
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
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

/** 聊天室：文本收发 / 文件 / 图片预览 / 长按菜单（复制·撤回·删除）。 */
@Composable
fun ChatRoomPage(peerId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    val peers by service.peers.collectAsState()
    val all by service.messages.collectAsState()
    val peer = peers.firstOrNull { it.id == peerId }
    val list = all[peerId].orEmpty()
    var draft by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<ChatMessage?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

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
            if (saved != null) service.setLocalPath(peerId, m.id, saved)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val p = peer ?: return@rememberLauncherForActivityResult
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val name = queryName(ctx, uri) ?: "file"
                    val dir = File(ctx.filesDir, "chat/share").apply { mkdirs() }
                    val out = File(dir, name)
                    ctx.contentResolver.openInputStream(uri)!!.use { ins ->
                        out.outputStream().use { ins.copyTo(it) }
                    }
                    out
                }.getOrNull()
            } ?: return@launch
            withContext(Dispatchers.IO) { service.sendShare(p, file) }
        }
    }

    LaunchedEffect(list.size) {
        if (list.isNotEmpty()) listState.animateScrollToItem(list.size - 1)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PeerAvatar(peerId, peer?.name ?: "?", size = 36.dp, corner = 18.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(peer?.name ?: "未知设备", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground)
                Text(
                    when {
                        peer == null -> "设备离线"
                        peer.online -> "在线 · ${peer.ip}"
                        else -> "离线 · ${peer.ip}"
                    },
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(list, key = { it.id }) { m ->
                Bubble(
                    m,
                    downloading = downloading == m.id,
                    onDownload = { download(m) },
                    onLongPress = { menuFor = m },
                    onPreview = { path -> preview = path },
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (draft.isEmpty()) {
                    Text("输入消息…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.size(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .clickableNoRipple { picker.launch(arrayOf("*/*")) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.AttachFile, contentDescription = "发送文件",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.size(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickableNoRipple {
                        val p = peer ?: return@clickableNoRipple
                        if (draft.trim().isNotEmpty()) {
                            service.sendText(p, draft)
                            draft = ""
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送",
                    tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }

    // 长按菜单
    val m = menuFor
    if (m != null) {
        val canRecall = m.mine && !m.recalled && System.currentTimeMillis() - m.ts <= 120_000
        Dialog(onDismissRequest = { menuFor = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(8.dp),
            ) {
                MenuItem("复制") {
                    if (!m.isFile) {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("msg", m.text))
                    }
                    menuFor = null
                }
                if (canRecall) MenuItem("撤回（2 分钟内）") {
                    val p = peer
                    if (p != null) service.recallMessage(p, m.id)
                    menuFor = null
                }
                MenuItem("删除这条（仅本机）") {
                    service.deleteMessage(peerId, m.id)
                    menuFor = null
                }
                MenuItem("取消") { menuFor = null }
            }
        }
    }

    // 图片全屏预览
    val pv = preview
    if (pv != null) {
        Dialog(onDismissRequest = { preview = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(Color.Black)
                    .clickableNoRipple { preview = null },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = pv, contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }.padding(horizontal = 18.dp, vertical = 13.dp),
    ) {
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: ChatMessage,
    downloading: Boolean = false,
    onLongPress: () -> Unit = {},
    onDownload: () -> Unit = {},
    onPreview: (String) -> Unit = {},
) {
    if (m.recalled) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                if (m.mine) "你撤回了一条消息" else "对方撤回了一条消息",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        return
    }
    val mine = m.mine
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (mine) 18.dp else 4.dp,
                        bottomEnd = if (mine) 4.dp else 18.dp,
                    )
                )
                .background(
                    if (mine) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface
                )
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            when {
                m.isImage -> {
                    // 图片：本地/远端缩略 → 点击全屏
                    val src = m.localPath ?: m.url
                    if (src != null) {
                        AsyncImage(
                            model = src, contentDescription = m.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(180.dp).clip(RoundedCornerShape(12.dp))
                                .clickable { onPreview(src) },
                        )
                    } else {
                        Text("图片：${m.fileName ?: ""}（点击下载）", color = if (mine) Color.White
                        else MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                    }
                }
                m.isFile -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = null,
                            tint = if (mine) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Column {
                            Text(m.fileName ?: "file",
                                color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                when {
                                    m.localPath != null -> "已保存"
                                    downloading -> "下载中…"
                                    else -> "${m.fileSize / 1024} KB · 点击下载"
                                },
                                color = if (mine) Color.White.copy(alpha = 0.7f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                            )
                        }
                        if (m.localPath == null) {
                            Spacer(Modifier.size(6.dp))
                            Box(
                                Modifier.size(34.dp).clip(CircleShape)
                                    .background(if (mine) Color.White.copy(alpha = 0.2f)
                                    else MaterialTheme.colorScheme.primary)
                                    .clickableNoRipple { onDownload() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = "下载",
                                    tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        m.text,
                        color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                fmtTime(m.ts) + when {
                    m.failed -> " · 发送失败"
                    m.pending -> " · 发送中…"
                    else -> ""
                },
                color = if (mine) Color.White.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 9.sp,
            )
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.then(
        Modifier.clickable(
            interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
            indication = null,
        ) { onClick() }
    )

private fun queryName(ctx: Context, uri: Uri): String? {
    return runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()
}
