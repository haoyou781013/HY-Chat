package com.hy.hyrj.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hy.hyrj.data.AvatarStore
import com.hy.hyrj.data.ChatService
import java.io.File

/** 好友头像：有缓存（chat/avatars/<id>.png）就先显示图片，否则首字色块；头像版本变化（avatarsTick）自动刷新。 */
@Composable
fun PeerAvatar(peerId: String, name: String, size: Dp = 44.dp, corner: Dp = 14.dp) {
    val ctx = LocalContext.current
    val tick by ChatService.get(ctx).avatarsTick.collectAsState()
    val shape = RoundedCornerShape(corner)
    val f: File = AvatarStore.friendFile(ctx, peerId)
    Box(
        Modifier.size(size).clip(shape).background(avatarColor(peerId)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = Color.White,
            fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
        if (f.isFile) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(f)
                    .memoryCacheKey("${f.path}:${f.lastModified()}:$tick").build(),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape),
            )
        }
    }
}

/** 本机头像（chat/avatar.png）；没有则首字色块。 */
@Composable
fun LocalAvatar(name: String, tick: Int, size: Dp = 52.dp, corner: Dp = 17.dp) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(corner)
    val f = AvatarStore.localFile(ctx)
    Box(
        Modifier.size(size).clip(shape).background(Color(0xFF5B8DEF)),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = Color.White,
            fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
        if (f.isFile) {
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(f)
                    .memoryCacheKey("${f.path}:${f.lastModified()}:$tick").build(),
                contentDescription = "我的头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape),
            )
        }
    }
}
