package com.hy.hyrj.data

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID

/**
 * 局域网聊天核心（从 Flutter 版 chat_service.dart 迁移的文本部分）。
 *
 * 协议保持一致：
 *   UDP 组播 224.0.0.167:53317
 *   hello 帧：{"t":"hello","id","name","pk","fp","spk","av","sign","ts"}
 *   msg   帧：{"t":"msg","dev","from","id","ts","text"}
 * 暂未迁移：好友加密/RSA 公钥交换、MQTT 中继、蓝牙、文件、通知。
 */
class ChatService private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: DatagramSocket? = null
    private var beatThread: Thread? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile private var running = false

    val localId: String by lazy {
        val f = File(appContext.filesDir, "chat/profile.json")
        if (f.isFile) {
            runCatching { JSONObject(f.readText()).optString("id") }.getOrNull().orEmpty()
                .ifEmpty { newId().also { saveProfile(f, it, localName0()) } }
        } else newId().also { saveProfile(f, it, localName0()) }
    }

    var localName: String = localName0()
    var localSignature: String = ""

    private val profileFile: File by lazy { File(appContext.filesDir, "chat/profile.json") }

    fun loadProfile() {
        runCatching {
            if (!profileFile.isFile) return
            val o = JSONObject(profileFile.readText())
            localName = o.optString("name").ifBlank { localName0() }
            localSignature = o.optString("signature")
        }
    }

    fun setProfile(name: String, signature: String) {
        localName = name.trim().ifBlank { localName0() }
        localSignature = signature
        runCatching {
            profileFile.parentFile?.mkdirs()
            profileFile.writeText(JSONObject().apply {
                put("id", localId); put("name", localName); put("signature", localSignature)
            }.toString())
        }
    }
    private val identity by lazy { CryptoService.identity(appContext) }

    /** webrtc 信令回调 (ip, type, payload) */
    var onSignal: ((String, String, JSONObject) -> Unit)? = null

    private val _peers = MutableStateFlow<List<ChatPeer>>(emptyList())
    val peers: StateFlow<List<ChatPeer>> = _peers

    /** 好友头像更新计数（UI 观察以刷新）。 */
    private val _avatarsTick = MutableStateFlow(0)
    val avatarsTick: StateFlow<Int> = _avatarsTick
    private val avatarSyncing = java.util.Collections.synchronizedSet(HashSet<String>())

    private val _messages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    val messages: StateFlow<Map<String, List<ChatMessage>>> = _messages

    private val storeFile: File by lazy { File(appContext.filesDir, "chat/messages.json") }

    fun start() {
        if (running) return
        running = true
        FriendStore.load(appContext)
        loadProfile()
        Notify.init(appContext)
        startAvatarServer()
        ScreenStreamService.startServer(appContext)
        initBluetooth()
        MqttRelay.loadPreference(appContext)
        MqttRelay.onMessage = { _, obj ->
            when (obj.optString("t")) {
                "msg" -> onMessage(obj, "")
                "share" -> onShareLink(obj, "")
                "ack" -> onAck(obj)
            }
        }
        MqttRelay.start(localId)
        scope.launch { loadMessages() }
        scope.launch { runSocket() }
    }

    private suspend fun runSocket() {
        try {
            socket = DatagramSocket(53317, null).apply {
                reuseAddress = true
                broadcast = true
            }
            joinMulticast()
            sendHello()
            beatThread = Thread {
                while (running) {
                    runCatching { sendHello() }
                    sweepPeers()
                    Thread.sleep(3000)
                }
            }.also { it.isDaemon = true; it.start() }
            val buf = ByteArray(64 * 1024)
            while (running) {
                val pkt = DatagramPacket(buf, buf.size)
                socket!!.receive(pkt)
                val ip = pkt.address.hostAddress ?: continue
                if (ip == "127.0.0.1") continue
                onDatagram(String(pkt.data, 0, pkt.length, Charsets.UTF_8), ip)
            }
        } catch (t: Throwable) {
            socket?.close(); socket = null
            running = false
        }
    }

    private fun joinMulticast() {
        runCatching {
            val wm = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wm.createMulticastLock("hy-rj").apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun sendHello() {
        val s = socket ?: return
        val payload = JSONObject().apply {
            put("t", "hello"); put("id", localId); put("name", localName)
            put("sign", ""); put("pk", identity.publicKey)
            put("fp", identity.fingerprint); put("spk", identity.signPublicKey)
            put("av", AvatarStore.localUpdatedAt(appContext)); put("ts", System.currentTimeMillis())
        }.toString()
        runCatching {
            val data = payload.toByteArray()
            s.send(DatagramPacket(data, data.size,
                InetAddress.getByName(GROUP), PORT))
        }
    }

    private fun onDatagram(raw: String, ip: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (obj.optString("t")) {
            "hello" -> onHello(obj, ip)
            "msg" -> onMessage(obj, ip)
            "ack" -> onAck(obj)
            "share" -> onShareLink(obj, ip)
            "recall" -> onRecall(obj, ip)
            else -> if (obj.optString("t").startsWith("webrtc_")) {
                onSignal?.invoke(ip, obj.optString("t"), obj)
            }
        }
    }

    private fun onHello(obj: JSONObject, ip: String) {
        val id = obj.optString("id")
        if (id.isEmpty() || id == localId) return
        val name = obj.optString("name").ifBlank { id }
        val now = System.currentTimeMillis()
        val list = _peers.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx].apply {
                this.name = name; this.ip = ip; lastSeen = now
                publicKey = obj.optString("pk"); fingerprint = obj.optString("fp")
                signPublicKey = obj.optString("spk"); avatarUpdatedAt = obj.optLong("av")
                signature = obj.optString("sign")
            }
        } else {
            list.add(ChatPeer(id, name, ip, now).apply {
                publicKey = obj.optString("pk"); fingerprint = obj.optString("fp")
                signPublicKey = obj.optString("spk"); avatarUpdatedAt = obj.optLong("av")
                signature = obj.optString("sign")
            })
        }
        _peers.value = list

        // 对方头像版本更新 → 拉取（去重）
        val p = list.firstOrNull { it.id == id } ?: return
        val av = obj.optLong("av")
        if (ip.isNotBlank() && AvatarStore.needsSync(appContext, id, av) && avatarSyncing.add(id)) {
            scope.launch(Dispatchers.IO) {
                try { requestAvatar(id, ip) } finally { avatarSyncing.remove(id) }
            }
        }
    }

    /** TCP filePort(53318)：发 avreq → 收 av 头 + 图片字节 → 存好友头像缓存。 */
    private fun requestAvatar(peerId: String, ip: String) {
        runCatching {
            java.net.Socket().use { sock ->
                sock.connect(java.net.InetSocketAddress(ip, FILE_PORT), 5000)
                sock.soTimeout = 8000
                sock.getOutputStream().apply {
                    write("{\"t\":\"avreq\"}\n".toByteArray())
                    flush()
                }
                val input = java.io.BufferedInputStream(sock.getInputStream())
                val line = readLineLimited(input, 64 * 1024) ?: return
                val obj = JSONObject(line)
                if (obj.optString("t") != "av") return
                val size = obj.optInt("size")
                val at = obj.optLong("at")
                if (size <= 0 || size > 4 * 1024 * 1024) return
                val buf = ByteArray(size)
                var off = 0
                while (off < size) {
                    val n = input.read(buf, off, size - off)
                    if (n <= 0) break
                    off += n
                }
                if (off == size) {
                    AvatarStore.saveFriend(appContext, peerId, at, buf)
                    _avatarsTick.value = _avatarsTick.value + 1
                }
            }
        }
    }

    private fun readLineLimited(input: java.io.InputStream, limit: Int): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) return buf.toString("UTF-8")
            if (buf.size() >= limit) return null
            buf.write(b)
        }
    }

    /** TCP 53318：收 avreq → 回 av 头 + 本机头像字节。 */
    private fun startAvatarServer() {
        Thread {
            try {
                val ss = java.net.ServerSocket(FILE_PORT, 8, java.net.InetAddress.getByName("0.0.0.0"))
                while (running) {
                    val s = runCatching { ss.accept() }.getOrNull() ?: break
                    Thread { serveAvatar(s) }.apply { isDaemon = true; start() }
                }
            } catch (_: Throwable) {}
        }.apply { isDaemon = true; start() }
    }

    private fun serveAvatar(sock: java.net.Socket) {
        runCatching {
            sock.soTimeout = 5000
            sock.use { s ->
                val line = readLineLimited(s.getInputStream(), 4096) ?: return@use
                if (JSONObject(line).optString("t") != "avreq") return@use
                val f = AvatarStore.localFile(appContext)
                if (!f.isFile) return@use
                val bytes = f.readBytes()
                val head = JSONObject().apply {
                    put("t", "av"); put("size", bytes.size); put("at", f.lastModified())
                }.toString() + "\n"
                val out = s.getOutputStream()
                out.write(head.toByteArray())
                out.write(bytes)
                out.flush()
            }
        }
    }

    /// ── 蓝牙兜底 ──
    private fun initBluetooth() {
        val bt = BtChatService
        bt.onLine = { addr, line ->
            val obj = runCatching { JSONObject(line) }.getOrNull()
            if (obj != null) {
                when (obj.optString("t")) {
                    "ack" -> onAck(obj)
                    "msg" -> {
                        var peer = _peers.value.firstOrNull { it.id == "bt:$addr" }
                        if (peer == null) {
                            peer = ChatPeer("bt:$addr", obj.optString("from", addr), addr,
                                System.currentTimeMillis(), via = "bt")
                            _peers.value = _peers.value + peer
                        }
                        onMessage(obj, addr)
                    }
                }
            }
        }
        bt.onConnected = { addr ->
            val list = _peers.value.toMutableList()
            val i = list.indexOfFirst { it.id == "bt:$addr" }
            if (i >= 0) list[i].lastSeen = System.currentTimeMillis()
            else list.add(ChatPeer("bt:$addr", addr, addr, System.currentTimeMillis(), via = "bt"))
            _peers.value = list
        }
        bt.onDisconnected = { addr ->
            _peers.value = _peers.value.map { if (it.id == "bt:$addr") it.copy(lastSeen = 0L) else it }
        }
        bt.onFile = { addr, path, name, size ->
            // 蓝牙收到的文件：作为文件消息进会话（localPath 已保存）
            val pid = "bt:$addr"
            append(pid, ChatMessage(
                id = UUID.randomUUID().toString(), peerId = pid,
                fromName = _peers.value.firstOrNull { it.id == pid }?.name ?: addr,
                text = "", ts = System.currentTimeMillis(), mine = false,
                fileName = name, fileSize = size, localPath = path,
            ))
        }
        if (UiPrefs.btListen(appContext) && BtChatService.isEnabled(appContext) && BtChatService.hasPermission(appContext)) {
            runCatching { BtChatService.startServer(appContext) }
        }
    }

    /** 单播 hello 到指定 IP（好友页「手动添加 IP」发现用）。 */
    fun sendHelloTo(ip: String): Boolean {
        val s = socket ?: return false
        val payload = JSONObject().apply {
            put("t", "hello"); put("id", localId); put("name", localName)
            put("sign", localSignature); put("pk", identity.publicKey)
            put("fp", identity.fingerprint); put("spk", identity.signPublicKey)
            put("av", AvatarStore.localUpdatedAt(appContext)); put("ts", System.currentTimeMillis())
        }.toString()
        return runCatching {
            val data = payload.toByteArray()
            s.send(DatagramPacket(data, data.size, InetAddress.getByName(ip), PORT))
            true
        }.getOrDefault(false)
    }

    /** 重新广播 hello（头像/资料变更后）。 */
    fun announce() { runCatching { sendHello() } }

    private fun onMessage(obj: JSONObject, ip: String) {
        val peer = _peers.value.firstOrNull { it.id == obj.optString("dev") }
            ?: _peers.value.firstOrNull { it.ip == ip }
            ?: return
        // 加密帧：用对方的公钥（好友表优先，其次 hello 帧里的 pk）解密
        var text = obj.optString("text")
        if (obj.optString("e") == "1") {
            val peerPk = FriendStore.byId(peer.id)?.publicKey
                ?: peer.publicKey.orEmpty()
            if (peerPk.isNotEmpty()) {
                text = CryptoService.decryptText(appContext, peerPk, obj.optString("p")) ?: ""
            }
            if (text.isEmpty()) return
        }
        val msg = ChatMessage(
            id = obj.optString("id", UUID.randomUUID().toString()),
            peerId = peer.id,
            fromName = obj.optString("from", peer.name),
            text = text,
            ts = obj.optLong("ts", System.currentTimeMillis()),
            mine = false,
        )
        append(peer.id, msg)
        if (msg.text.isNotBlank()) {
            runCatching { Notify.show(appContext, peer.name, msg.text, peer.id) }
        }
        sendAck(peer)
        // 任何消息都刷新在线状态（直接改 lastSeen，避免覆盖对方昵称）
        val list = _peers.value.toMutableList()
        val i = list.indexOfFirst { it.id == peer.id }
        if (i >= 0) {
            list[i].lastSeen = System.currentTimeMillis()
            _peers.value = list
        }
    }

    fun sendText(peer: ChatPeer, text: String): Boolean {
        val body = text.trim()
        if (body.isEmpty()) return false
        val msg = ChatMessage(
            id = UUID.randomUUID().toString(),
            peerId = peer.id, fromName = localName, text = body,
            ts = System.currentTimeMillis(), mine = true,
        )
        if (peer.via == "bt") {
            val frame = JSONObject().apply {
                put("t", "msg"); put("dev", localId); put("from", localName)
                put("id", msg.id); put("ts", msg.ts); put("text", body)
            }.toString()
            val ok = BtChatService.send(peer.ip, frame)
            append(peer.id, msg.copy(pending = ok, failed = !ok))
            return ok
        }
        val s = socket
        if (s == null) { append(peer.id, msg.copy(failed = true)); return false }
        val sig = CryptoService.sign(appContext, "${msg.id}|${msg.fromName}|${msg.ts}|$body")
        val friend = FriendStore.byId(peer.id)
        val payloadObj = if (friend != null && friend.publicKey.isNotEmpty()) {
            val enc = CryptoService.encryptText(appContext, friend.publicKey, body)
            if (enc == null) {
                append(peer.id, msg.copy(failed = true)); return false
            }
            JSONObject().apply {
                put("t", "msg"); put("e", "1"); put("p", enc)
                put("dev", localId); put("id", msg.id); put("from", localName)
                put("ts", msg.ts); if (sig != null) put("sig", sig)
            }
        } else {
            JSONObject().apply {
                put("t", "msg"); put("dev", localId); put("from", localName)
                put("id", msg.id); put("ts", msg.ts); put("text", body)
                if (sig != null) put("sig", sig)
            }
        }
        val ok = runCatching {
            val payload = payloadObj.toString().toByteArray()
            s.send(DatagramPacket(payload, payload.size, InetAddress.getByName(peer.ip), PORT))
            true
        }.getOrDefault(false)
        val relayOk = if (!ok) MqttRelay.publish(peer.id, payloadObj) else false
        append(peer.id, msg.copy(pending = ok || relayOk, failed = !(ok || relayOk)))
        if (ok || relayOk) {
            scope.launch {
                kotlinx.coroutines.delay(15000)
                setMessageState(peer.id, msg.id) { m ->
                    if (m.pending) m.copy(pending = false, failed = true) else m
                }
            }
        }
        return ok
    }

    private fun append(peerId: String, msg: ChatMessage) {
        val all = _messages.value.toMutableMap()
        val list = (all[peerId] ?: emptyList()).toMutableList()
        if (list.none { it.id == msg.id }) list.add(msg)
        all[peerId] = list.takeLast(500)
        _messages.value = all
        scope.launch { persist() }
    }

    fun messagesFor(peerId: String): List<ChatMessage> = _messages.value[peerId] ?: emptyList()

    /** 撤回消息（2 分钟内）：广播 recall 帧并本地标记。 */
    fun recallMessage(peer: ChatPeer, msgId: String): Boolean {
        val m = messagesFor(peer.id).firstOrNull { it.id == msgId } ?: return false
        if (!m.mine || m.recalled) return false
        setMessageState(peer.id, msgId) { it.copy(recalled = true) }
        val s = socket ?: return true
        runCatching {
            val data = JSONObject().apply {
                put("t", "recall"); put("dev", localId); put("from", localName)
                put("id", msgId); put("ts", System.currentTimeMillis())
            }.toString().toByteArray()
            s.send(DatagramPacket(data, data.size, InetAddress.getByName(peer.ip), PORT))
        }
        return true
    }

    private fun onRecall(obj: JSONObject, ip: String) {
        val peer = _peers.value.firstOrNull { it.id == obj.optString("dev") } ?: return
        val id = obj.optString("id").ifEmpty { return }
        setMessageState(peer.id, id) { it.copy(recalled = true) }
    }

    /** 仅删本机记录。 */
    fun deleteMessage(peerId: String, msgId: String) {
        val all = _messages.value.toMutableMap()
        val list = all[peerId] ?: return
        all[peerId] = list.filterNot { it.id == msgId }
        _messages.value = all
        scope.launch { persist() }
    }

    /** 发送 webrtc 信令（UDP 单播，type = webrtc_offer / webrtc_answer / webrtc_ice）。 */
    fun sendSignal(peer: ChatPeer, type: String, data: JSONObject): Boolean {
        val s = socket ?: return false
        return runCatching {
            val payload = JSONObject().apply {
                put("t", type); put("dev", localId); put("from", localName)
                data.keys().forEach { k -> put(k, data.get(k)) }
            }.toString().toByteArray()
            s.send(DatagramPacket(payload, payload.size, InetAddress.getByName(peer.ip), PORT))
            true
        }.getOrDefault(false)
    }

    /** 发送文件：启动 HTTP 分享，帧里带 url。 */
    fun sendShare(peer: ChatPeer, file: File): Boolean {
        val url = ShareServer.shareUrl(file.absolutePath) ?: return false
        val msg = ChatMessage(
            id = UUID.randomUUID().toString(),
            peerId = peer.id, fromName = localName, text = "",
            ts = System.currentTimeMillis(), mine = true,
            fileName = file.name, fileSize = file.length(), url = url,
            localPath = file.absolutePath,
        )
        val s = socket
        if (s == null) { append(peer.id, msg.copy(failed = true)); return false }
        val ok = runCatching {
            val data = JSONObject().apply {
                put("t", "share"); put("dev", localId); put("from", localName)
                put("id", msg.id); put("ts", msg.ts)
                put("name", file.name); put("size", file.length()); put("url", url)
            }.toString().toByteArray()
            s.send(DatagramPacket(data, data.size, InetAddress.getByName(peer.ip), PORT))
            true
        }.getOrDefault(false)
        if (!ok) {
            val frame = JSONObject().apply {
                put("t", "share"); put("dev", localId); put("from", localName)
                put("id", msg.id); put("ts", msg.ts)
                put("name", file.name); put("size", file.length()); put("url", url)
            }
            MqttRelay.publish(peer.id, frame)
        }
        append(peer.id, msg.copy(failed = !ok))
        return ok
    }

    private fun onShareLink(obj: JSONObject, ip: String) {
        val peer = _peers.value.firstOrNull { it.id == obj.optString("dev") }
            ?: FriendStore.byId(obj.optString("dev"))
                ?.let { ChatPeer(it.id, it.name, ip, System.currentTimeMillis()) }
            ?: return
        val sid = obj.optString("id").ifEmpty { UUID.randomUUID().toString() }
        if (messagesFor(peer.id).any { it.id == sid }) return
        val url = obj.optString("url").ifEmpty { obj.optString("path") }
        if (url.isEmpty()) return
        append(peer.id, ChatMessage(
            id = sid, peerId = peer.id, fromName = obj.optString("from", peer.name),
            text = "", ts = obj.optLong("ts", System.currentTimeMillis()), mine = false,
            fileName = obj.optString("name").ifEmpty { "file" },
            fileSize = obj.optLong("size"), url = url,
        ))
    }

    private fun sendAck(peer: ChatPeer) {
        val s = socket ?: return
        runCatching {
            val data = JSONObject().apply {
                put("t", "ack"); put("dev", localId)
            }.toString().toByteArray()
            s.send(DatagramPacket(data, data.size, InetAddress.getByName(peer.ip), PORT))
        }
    }

    private fun onAck(obj: JSONObject) {
        val dev = obj.optString("dev")
        val id = obj.optString("id")
        val pid = if (dev.isNotEmpty()) dev else return
        if (id.isEmpty()) {
            // 只带设备 id 的 ack：清掉该会话所有 pending
            val all = _messages.value.toMutableMap()
            val list = all[pid] ?: return
            all[pid] = list.map { if (it.pending) it.copy(pending = false) else it }
            _messages.value = all
            scope.launch { persist() }
            return
        }
        setMessageState(pid, id) { m -> m.copy(pending = false) }
    }

    fun setLocalPath(peerId: String, msgId: String, path: String) {
        setMessageState(peerId, msgId) { it.copy(localPath = path) }
    }

    private fun setMessageState(peerId: String, msgId: String, f: (ChatMessage) -> ChatMessage) {
        val all = _messages.value.toMutableMap()
        val list = all[peerId] ?: return
        var changed = false
        val next = list.map { m ->
            if (m.id == msgId) { val n = f(m); if (n != m) changed = true; n } else m
        }
        if (!changed) return
        all[peerId] = next
        _messages.value = all
        scope.launch { persist() }
    }

    private fun sweepPeers() {
        val now = System.currentTimeMillis()
        val list = _peers.value.filter { now - it.lastSeen < 15000 || it.ip.isEmpty() }
        if (list.size != _peers.value.size) _peers.value = list
    }

    private suspend fun loadMessages() {
        runCatching {
            if (!storeFile.isFile) return
            val root = JSONObject(storeFile.readText())
            val all = mutableMapOf<String, List<ChatMessage>>()
            root.keys().forEach { pid ->
                val arr = root.optJSONArray(pid) ?: return@forEach
                val list = mutableListOf<ChatMessage>()
                for (i in 0 until arr.length()) list.add(ChatMessage.fromJson(arr.getJSONObject(i)))
                all[pid] = list
            }
            _messages.value = all
        }
    }

    private fun persist() {
        runCatching {
            storeFile.parentFile?.mkdirs()
            val root = JSONObject()
            _messages.value.forEach { (pid, list) ->
                val arr = JSONArray()
                list.forEach { arr.put(it.toJson()) }
                root.put(pid, arr)
            }
            storeFile.writeText(root.toString())
        }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }; socket = null
        runCatching { beatThread?.interrupt() }; beatThread = null
        runCatching { multicastLock?.release() }; multicastLock = null
        runCatching { persist() }
    }

    private fun saveProfile(f: File, id: String, name: String) {
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(JSONObject().put("id", id).put("name", name).toString())
        }
    }

    private fun localName0(): String =
        runCatching { android.os.Build.MODEL }.getOrDefault("HY设备")

    private fun newId(): String = UUID.randomUUID().toString()

    companion object {
        const val PORT = 53317
        const val FILE_PORT = 53318
        const val GROUP = "224.0.0.167"
        @Volatile private var inst: ChatService? = null
        fun get(ctx: Context): ChatService =
            inst ?: synchronized(this) {
                inst ?: ChatService(ctx.applicationContext).also { inst = it }
            }
    }
}
