package com.hy.hyrj.data

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 蓝牙兜底（RFCOMM 文本 + 文件，对齐 Flutter 版 bt 通道）：
 * 服务端 listenUsingRfcommWithServiceRecord 监听固定 UUID，客户端 connect 已配对设备；
 * 行协议：普通行 = JSON 帧（msg/ack）；文件为 @@FILE:<b64 {name,size}> / @@CHUNK:<b64> / @@END。
 */
object BtChatService {
    private val BT_UUID: UUID = UUID.fromString("7d8b1c00-3f5e-4a1c-9b2a-1f3c5d7e9a20")
    private val clients = ConcurrentHashMap<String, BluetoothSocket>()
    private var server: BluetoothServerSocket? = null

    val connected = MutableStateFlow<Set<String>>(emptySet())
    var onLine: ((String, String) -> Unit)? = null          // (address, line)
    var onConnected: ((String) -> Unit)? = null
    var onDisconnected: ((String) -> Unit)? = null
    var onFile: ((String, String, String, Long) -> Unit)? = null

    fun adapter(ctx: Context): BluetoothAdapter? = runCatching {
        (ctx.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    }.getOrNull()

    fun hasPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                    ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isEnabled(ctx: Context): Boolean = runCatching { adapter(ctx)?.isEnabled == true }.getOrDefault(false)

    fun paired(ctx: Context): List<Pair<String, String>> {
        val a = adapter(ctx) ?: return emptyList()
        if (!hasPermission(ctx)) return emptyList()
        return runCatching {
            a.bondedDevices.orEmpty().map { it.address to (it.name ?: it.address) }
        }.getOrDefault(emptyList())
    }

    /** 启动 RFCOMM 监听（需权限 + 蓝牙开）。 */
    fun startServer(ctx: Context): Boolean {
        val a = adapter(ctx) ?: return false
        if (!isEnabled(ctx) || !hasPermission(ctx)) return false
        if (server != null) return true
        return try {
            server = a.listenUsingRfcommWithServiceRecord("HY-RJ Chat", BT_UUID)
            Thread {
                while (true) {
                    val socket = try { server?.accept() ?: break } catch (_: Throwable) { break }
                    val addr = runCatching { socket.remoteDevice.address }.getOrNull().orEmpty()
                    if (addr.isNotEmpty()) {
                        clients[addr] = socket
                        connected.value = connected.value + addr
                        onConnected?.invoke(addr)
                        startReader(ctx, addr, socket)
                    }
                }
            }.apply { isDaemon = true; start() }
            true
        } catch (_: Throwable) {
            server = null; false
        }
    }

    fun stopServer() {
        runCatching { server?.close() }; server = null
    }

    /** 主动连接已配对设备（阻塞，IO 线程调用）。 */
    fun connect(ctx: Context, address: String): Pair<Boolean, String> {
        val a = adapter(ctx) ?: return false to "蓝牙不可用"
        if (!isEnabled(ctx)) return false to "蓝牙未开启"
        if (!hasPermission(ctx)) return false to "缺少蓝牙权限"
        if (clients.containsKey(address)) return true to ""
        var socket: BluetoothSocket? = null
        return try {
            val device = a.getRemoteDevice(address)
            socket = device.createRfcommSocketToServiceRecord(BT_UUID)
            runCatching { a.cancelDiscovery() }
            socket.connect()
            clients[address] = socket
            connected.value = connected.value + address
            onConnected?.invoke(address)
            startReader(ctx, address, socket)
            true to ""
        } catch (t: Throwable) {
            runCatching { socket?.close() }
            false to (t.message ?: t.toString())
        }
    }

    fun send(address: String, text: String): Boolean {
        val s = clients[address] ?: return false
        return runCatching {
            val out = s.outputStream
            out.write((text + "\n").toByteArray(Charsets.UTF_8))
            out.flush()
            true
        }.getOrDefault(false)
    }

    /** 文件：@@FILE:<b64 json> + 多行 @@CHUNK:<b64> + @@END。 */
    fun sendFile(address: String, path: String): Boolean {
        val s = clients[address] ?: return false
        val f = File(path)
        if (!f.isFile) return false
        return runCatching {
            val out = s.outputStream
            val head = Base64.encodeToString(
                JSONObject().put("name", f.name).put("size", f.length()).toString().toByteArray(),
                Base64.NO_WRAP,
            )
            out.write("@@FILE:$head\n".toByteArray())
            val buf = ByteArray(30 * 1024)
            f.inputStream().use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    val b64 = Base64.encodeToString(buf.copyOf(n), Base64.NO_WRAP)
                    out.write("@@CHUNK:$b64\n".toByteArray())
                }
            }
            out.write("@@END\n".toByteArray())
            out.flush()
            true
        }.getOrDefault(false)
    }

    private fun readLimitedLine(input: InputStream, limit: Int): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) return buf.toString("UTF-8")
            if (buf.size() >= limit) throw IllegalStateException("蓝牙行超过 $limit 字节")
            buf.write(b)
        }
    }

    private fun startReader(ctx: Context, address: String, socket: BluetoothSocket) {
        Thread {
            try {
                val input = socket.inputStream
                var fileBuf: ByteArrayOutputStream? = null
                var fileName = ""
                while (true) {
                    val line = readLimitedLine(input, 96 * 1024) ?: break
                    if (line.isEmpty()) continue
                    when {
                        line.startsWith("@@FILE:") -> runCatching {
                            val head = String(Base64.decode(line.removePrefix("@@FILE:"), Base64.NO_WRAP))
                            val obj = JSONObject(head)
                            fileName = obj.optString("name", "file")
                            fileBuf = ByteArrayOutputStream()
                        }
                        line.startsWith("@@CHUNK:") -> runCatching {
                            val buf = fileBuf ?: return@runCatching
                            buf.write(Base64.decode(line.removePrefix("@@CHUNK:"), Base64.NO_WRAP))
                        }
                        line == "@@END" -> {
                            val buf = fileBuf; fileBuf = null
                            if (buf != null) runCatching {
                                val dir = File(ctx.filesDir, "chat/bt_downloads").apply { mkdirs() }
                                val f = File(dir, fileName.replace('/', '_'))
                                f.writeBytes(buf.toByteArray())
                                onFile?.invoke(address, f.absolutePath, fileName, f.length())
                            }
                            fileName = ""
                        }
                        else -> onLine?.invoke(address, line)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                clients.remove(address)
                connected.value = connected.value - address
                runCatching { socket.close() }
                onDisconnected?.invoke(address)
            }
        }.apply { isDaemon = true; start() }
    }
}
