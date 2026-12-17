package com.hy.hyrj.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * 屏幕截图流（对齐 Flutter 版 screen_stream_service）：授权一次后按 1fps 截图（JPEG），
 * 经 TCP 53319（4 字节长度 + JPEG）发给好友；对端监听 53319 收到帧后显示。
 * 低带宽「告诉对方画面」用，非 WebRTC 实时共享。
 */
object ScreenStreamService {
    const val STREAM_PORT = 53319
    val state = MutableStateFlow("空闲")
    val frame = MutableStateFlow<Bitmap?>(null)

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var vd: VirtualDisplay? = null
    private var thread: Thread? = null
    private var server: ServerSocket? = null
    @Volatile private var running = false

    /** 常驻监听 53319（接收截图流）。 */
    fun startServer(ctx: Context) {
        Thread {
            try {
                server = ServerSocket(STREAM_PORT)
                while (true) {
                    val s = runCatching { server?.accept() }.getOrNull() ?: break
                    Thread { recvLoop(s) }.apply { isDaemon = true; start() }
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }
    }

    private fun recvLoop(s: Socket) {
        try {
            s.soTimeout = 15000
            val inp = DataInputStream(s.getInputStream())
            while (!s.isClosed) {
                val len = inp.readInt()
                if (len <= 0 || len > 4 * 1024 * 1024) break
                val buf = ByteArray(len)
                inp.readFully(buf)
                val bmp = BitmapFactory.decodeByteArray(buf, 0, len)
                if (bmp != null) {
                    frame.value = bmp
                    state.value = "收到屏幕流（截图流）"
                }
            }
        } catch (_: Throwable) {}
        finally { runCatching { s.close() } }
    }

    /** 发送方：从 MediaProjection 授权结果启动截图流。 */
    fun startShare(ctx: Context, peer: ChatPeer, resultCode: Int, data: Intent) {
        stop()
        val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = runCatching { mpm.getMediaProjection(resultCode, data) }.getOrNull() ?: run {
            state.value = "无法获取录屏授权"; return
        }
        projection = mp
        val dm = ctx.resources.displayMetrics
        val w = dm.widthPixels; val h = dm.heightPixels
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        vd = mp.createVirtualDisplay("hg-stream", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
        running = true
        state.value = "截图流已启动（1fps）"
        thread = Thread {
            var sock: Socket? = null
            try {
                sock = Socket()
                sock.connect(InetSocketAddress(peer.ip, STREAM_PORT), 5000)
                val out = DataOutputStream(sock.getOutputStream())
                while (running) {
                    val img = runCatching { r.acquireLatestImage() }.getOrNull()
                    if (img != null) {
                        var bmp: Bitmap? = null
                        try {
                            val plane = img.planes[0]
                            val rowStride = plane.rowStride
                            val pixelStride = plane.pixelStride
                            val rowPadding = rowStride - pixelStride * w
                            val bmpW = w + rowPadding / pixelStride
                            bmp = Bitmap.createBitmap(bmpW, h, Bitmap.Config.ARGB_8888)
                            bmp.copyPixelsFromBuffer(plane.buffer)
                            val crop = Bitmap.createBitmap(bmp, 0, 0, w, h)
                            val baos = ByteArrayOutputStream()
                            crop.compress(Bitmap.CompressFormat.JPEG, 60, baos)
                            val bytes = baos.toByteArray()
                            out.writeInt(bytes.size); out.write(bytes); out.flush()
                            bmp.recycle(); crop.recycle()
                        } catch (_: Throwable) { runCatching { bmp?.recycle() } }
                        finally { img.close() }
                    }
                    Thread.sleep(1000)
                }
            } catch (t: Throwable) {
                state.value = "截图流中断：${t.message}"
            } finally {
                runCatching { sock?.close() }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        runCatching { thread?.interrupt() }; thread = null
        runCatching { vd?.release() }; vd = null
        runCatching { reader?.close() }; reader = null
        runCatching { projection?.stop() }; projection = null
        state.value = "空闲"
    }
}
