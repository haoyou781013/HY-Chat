package com.hy.hyrj.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

/** 本机头像（chat/avatar.png，mtime 即版本）+ 好友头像缓存（chat/avatars/<peerId>.png）+ 版本表。 */
object AvatarStore {
    private const val SIZE = 256

    fun localFile(ctx: Context): File = File(ctx.filesDir, "chat/avatar.png")

    fun localUpdatedAt(ctx: Context): Long =
        localFile(ctx).let { if (it.isFile) it.lastModified() else 0L }

    /** 保存本机头像（居中裁方 → 256 → PNG），返回新版本（文件 mtime）。 */
    fun setLocal(ctx: Context, bytes: ByteArray): Long {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return 0L
        val side = minOf(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val square = Bitmap.createBitmap(src, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        val f = localFile(ctx)
        f.parentFile?.mkdirs()
        f.writeBytes(out.toByteArray())
        f.setLastModified(System.currentTimeMillis())
        return f.lastModified()
    }

    fun friendFile(ctx: Context, peerId: String): File =
        File(ctx.filesDir, "chat/avatars/${peerId.replace('/', '_')}.png")

    private fun sp(ctx: Context) = ctx.getSharedPreferences("avatar_ver", Context.MODE_PRIVATE)

    fun version(ctx: Context, peerId: String): Long = sp(ctx).getLong(peerId, 0L)

    /** 只在对方版本（hello.av）比缓存新时才重新拉。 */
    fun needsSync(ctx: Context, peerId: String, av: Long): Boolean =
        av > 0 && sp(ctx).getLong(peerId, 0L) < av

    fun saveFriend(ctx: Context, peerId: String, at: Long, bytes: ByteArray) {
        val f = friendFile(ctx, peerId)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
        sp(ctx).edit().putLong(peerId, at).apply()
    }
}
