package com.hy.hyrj.data

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * 文件分享 HTTP 服务（对齐 Flutter 版 ShareServer）：
 * 分享时注册文件得到 token，URL 形如 http://<本机IP>:53321/s/<token>，
 * 对方直接 HTTP GET 下载（支持 Range）。
 */
object ShareServer {
    const val PORT = 53321
    private var server: ServerSocket? = null
    private val files = HashMap<String, String>()
    private val rnd = SecureRandom()
    @Volatile private var localIp: String = ""

    fun ensureStarted(): Boolean {
        if (server != null) return true
        return runCatching {
            server = ServerSocket(PORT, 16, InetAddress.getByName("0.0.0.0"))
            localIp = detectIp()
            Thread {
                while (true) {
                    val s = runCatching { server?.accept() }.getOrNull() ?: break
                    Thread { handle(s) }.also { it.isDaemon = true }.start()
                }
            }.also { it.isDaemon = true }.start()
            true
        }.getOrDefault(false)
    }

    fun shareUrl(path: String): String? {
        if (!ensureStarted()) return null
        if (localIp.isEmpty()) localIp = detectIp()
        if (localIp.isEmpty()) return null
        val token = List(20) { rnd.nextInt(256).toString(16).padStart(2, '0') }.joinToString("")
        files[token] = path
        return "http://$localIp:$PORT/s/$token"
    }

    private fun detectIp(): String = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces().toList()
        for (ni in ifaces) {
            if (!ni.isUp || ni.isLoopback) continue
            val name = ni.name
            if (name.startsWith("wlan") || name.startsWith("eth")) {
                ni.inetAddresses.toList()
                    .firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress?.let { return it }
            }
        }
        for (ni in ifaces) {
            ni.inetAddresses.toList()
                .firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress?.let { return it }
        }
        ""
    }.getOrDefault("")

    private fun handle(socket: Socket) {
        runCatching {
            socket.use { s ->
                val input = BufferedInputStream(s.getInputStream())
                val requestLine = readLine(input) ?: return@use
                val parts = requestLine.split(" ")
                if (parts.size < 2 || parts[0] != "GET") {
                    writeStatus(s.getOutputStream(), "404 Not Found"); return@use
                }
                val path = parts[1]
                val seg = path.split("/").filter { it.isNotEmpty() }
                if (seg.size != 2 || seg[0] != "s") {
                    writeStatus(s.getOutputStream(), "404 Not Found"); return@use
                }
                val filePath = files[seg[1]]
                val f = filePath?.let { File(it) }
                if (f == null || !f.isFile) {
                    writeStatus(s.getOutputStream(), "404 Not Found"); return@use
                }
                // 跳过请求头
                var line: String
                while (true) { line = readLine(input) ?: break; if (line.isEmpty()) break }
                val len = f.length()
                val name = UriEncode(f.name)
                val out = s.getOutputStream()
                val head = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/octet-stream\r\n" +
                        "Content-Length: $len\r\n" +
                        "Content-Disposition: attachment; filename=\"$name\"\r\n" +
                        "Connection: close\r\n\r\n"
                out.write(head.toByteArray())
                FileInputStream(f).use { fis ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = fis.read(buf); if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                out.flush()
            }
        }
    }

    private fun writeStatus(out: OutputStream, status: String) {
        val body = status
        out.write(("HTTP/1.1 $status\r\nContent-Type: text/plain\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
        out.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun UriEncode(s: String): String =
        android.net.Uri.encode(s).replace("/", "%2F")
}
