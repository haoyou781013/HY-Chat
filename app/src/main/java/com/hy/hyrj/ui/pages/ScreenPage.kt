package com.hy.hyrj.ui.pages

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.hy.hyrj.ScreenFgs
import com.hy.hyrj.data.ChatPeer
import com.hy.hyrj.data.ChatService
import com.hy.hyrj.data.FriendStore
import com.hy.hyrj.data.WebRtcService
import org.webrtc.SurfaceViewRenderer

/**
 * 屏幕分享：WebRTC 实时共享（同一 WiFi 点对点，无需中转）。
 * 发送方：选好友 → 系统录屏授权 → 本地预览；接收方：收到 offer 自动显示对方屏幕。
 */
@Composable
fun ScreenPage() {
    val ctx = LocalContext.current
    val service = remember { ChatService.get(ctx) }
    val peers by service.peers.collectAsState()
    val friends by FriendStore.friends.collectAsState()
    val state by WebRtcService.state.collectAsState()
    var renderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var picked by remember { mutableStateOf<ChatPeer?>(null) }
    var showPick by remember { mutableStateOf(false) }
    var showPickStream by remember { mutableStateOf(false) }
    var streamPicked by remember { mutableStateOf<ChatPeer?>(null) }
    val streamFrame by com.hy.hyrj.data.ScreenStreamService.frame.collectAsState()
    val streamState by com.hy.hyrj.data.ScreenStreamService.state.collectAsState()

    LaunchedEffect(Unit) {
        WebRtcService.onRemoteTrack = { track ->
            renderer?.let { r -> runCatching { track.addSink(r) } }
        }
    }

    val mpm = remember { ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val p = picked
        val d = res.data
        if (res.resultCode == Activity.RESULT_OK && p != null && d != null) {
            runCatching { ctx.startForegroundService(Intent(ctx, ScreenFgs::class.java)) }
            WebRtcService.startShare(ctx, p, d)
        }
    }

    val streamProjection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val p = streamPicked
        val d = res.data
        if (res.resultCode == Activity.RESULT_OK && p != null && d != null) {
            runCatching { ctx.startForegroundService(Intent(ctx, ScreenFgs::class.java)) }
            com.hy.hyrj.data.ScreenStreamService.startShare(ctx, p, res.resultCode, d)
        }
    }

    // 可分享的好友（好友表 + 附近在线设备）
    val targets: List<ChatPeer> = remember(friends, peers) {
        val ft = friends.map { f ->
            peers.firstOrNull { it.id == f.id } ?: ChatPeer(f.id, f.name, "", System.currentTimeMillis())
        }
        ft + peers.filter { p -> friends.none { it.id == p.id } }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("屏幕分享", fontSize = 24.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("状态：$state", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (state != "空闲") {
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.error)
                        .clickable {
                            WebRtcService.stop()
                            runCatching { ctx.stopService(Intent(ctx, ScreenFgs::class.java)) }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) { Text("停止", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { showPick = true }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("WebRTC 实时分享", fontSize = 13.sp, color = Color.White,
                    fontWeight = FontWeight.SemiBold)
            }
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { showPickStream = true }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("截图流（低带宽）", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(10.dp))
        // 远端画面（接收）/ 本地预览（发送）
        AndroidView(
            factory = { c ->
                SurfaceViewRenderer(c).apply {
                    runCatching { init(WebRtcService.eglContext, null) }
                    setMirror(false)
                    renderer = this
                }
            },
            modifier = Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
        )
        if (streamFrame != null) {
            Spacer(Modifier.height(6.dp))
            Text("截图流：$streamState", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.Image(
                bitmap = streamFrame!!.asImageBitmap(),
                contentDescription = "截图流画面",
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(14.dp)),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("同一 Wi-Fi 点对点直连：对方在「屏幕」页自动显示你的屏幕；无需 STUN/TURN。",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (showPickStream) {
        Dialog(onDismissRequest = { showPickStream = false }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("截图流发给…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                targets.forEach { p ->
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable {
                                streamPicked = p; showPickStream = false
                                runCatching { streamProjection.launch(mpm.createScreenCaptureIntent()) }
                            }
                            .padding(vertical = 11.dp, horizontal = 6.dp),
                    ) { Text(p.name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface) }
                }
                Text("取消", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { showPickStream = false }.padding(vertical = 8.dp))
            }
        }
    }

    if (showPick) {
        Dialog(onDismissRequest = { showPick = false }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("分享屏幕给…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                if (targets.isEmpty()) {
                    Text("还没有好友，先去好友页配对", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    targets.forEach { p ->
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    picked = p; showPick = false
                                    runCatching { projection.launch(mpm.createScreenCaptureIntent()) }
                                }
                                .padding(vertical = 11.dp, horizontal = 6.dp),
                        ) {
                            Text(p.name + if (p.ip.isBlank()) "" else "（${p.ip}）",
                                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Text("取消", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { showPick = false }.padding(vertical = 8.dp))
            }
        }
    }
}
