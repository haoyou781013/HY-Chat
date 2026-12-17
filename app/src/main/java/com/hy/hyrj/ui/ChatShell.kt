package com.hy.hyrj.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hy.hyrj.ui.pages.ChatListPage
import com.hy.hyrj.ui.pages.ChatRoomPage
import com.hy.hyrj.ui.pages.FilesPage
import com.hy.hyrj.ui.pages.FriendsPage
import com.hy.hyrj.ui.pages.ScreenPage
import com.hy.hyrj.ui.pages.SettingsPage
import kotlinx.coroutines.launch

private data class RjTab(val label: String, val icon: ImageVector)

/** 应用外壳：原 Flutter 版布局（5 tab + 页面平移），底栏沿用 HYLinux 的玻璃胶囊。 */
@Composable
fun ChatShell(initialPeer: String? = null) {
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        // Service callbacks: 收到 webrtc_* 信令 → WebRtcService
        com.hy.hyrj.data.ChatService.get(appCtx).onSignal = { ip, type, obj ->
            com.hy.hyrj.data.WebRtcService.onSignal(appCtx, ip, type, obj)
        }
    }
    val tabs = listOf(
        RjTab("聊天", androidx.compose.material.icons.Icons.Outlined.ChatBubbleOutline),
        RjTab("好友", androidx.compose.material.icons.Icons.Outlined.People),
        RjTab("文件", androidx.compose.material.icons.Icons.Outlined.Folder),
        RjTab("屏幕", androidx.compose.material.icons.Icons.Outlined.ScreenShare),
        RjTab("设置", androidx.compose.material.icons.Icons.Outlined.Settings),
    )
    val pager = rememberPagerState { tabs.size }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var openPeer by rememberSaveable { mutableStateOf(initialPeer) }
    LaunchedEffect(Unit) {
        // 通知点开（onNewIntent）带来的会话
        com.hy.hyrj.MainActivity.pendingPeer?.let {
            openPeer = it
            com.hy.hyrj.MainActivity.pendingPeer = null
        }
    }
    val scope = rememberCoroutineScope()

    // 只在页面「停稳」时同步：animateScrollToPage 过程中 currentPage 会依次
    // 经过中间页（0→1→2→3→4），用 currentPage 同步会把 index 反复改回中间值——
    // 表现为目标前一格先亮一下再恢复。settledPage 只在滚动结束后变化。
    LaunchedEffect(pager.settledPage) { index = pager.settledPage }

    val peerId = openPeer
    if (peerId != null) {
        ChatRoomPage(peerId = peerId, onBack = { openPeer = null })
        return
    }

    Box(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            contentPadding = PaddingValues(bottom = 88.dp),
        ) { page ->
            when (page) {
                0 -> ChatListPage(onOpenPeer = { openPeer = it })
                1 -> FriendsPage(onOpenChat = { openPeer = it })
                2 -> FilesPage()
                3 -> ScreenPage()
                4 -> SettingsPage()
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(999.dp),
                ),
        ) {
            // 等宽 5 格：指示器 / 图标 / 文字共用同一套 itemWidth，
            // 避免之前「指示器自己算 offset」与 Column 实际位置脱节。
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                val itemWidth = maxWidth / tabs.size
                val pos by animateFloatAsState(
                    targetValue = index.toFloat(),
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    label = "rj-indicator",
                )
                Box(
                    Modifier
                        .offset(x = itemWidth * pos)
                        .width(itemWidth)
                        .height(50.dp)
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                )
                Row(Modifier.fillMaxSize()) {
                    tabs.forEachIndexed { i, t ->
                        val selected = i == index
                        Column(
                            Modifier
                                .width(itemWidth)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    index = i
                                    scope.launch { pager.animateScrollToPage(i) }
                                }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                t.icon,
                                contentDescription = t.label,
                                modifier = Modifier.size(22.dp),
                                tint = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                t.label,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}
