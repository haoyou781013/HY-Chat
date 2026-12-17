package com.hy.hyrj.data

import org.json.JSONObject

/** 局域网内的一个设备（对端）。 */
data class ChatPeer(
    val id: String,
    var name: String,
    var ip: String,
    var lastSeen: Long,
    val via: String = "lan",
    var publicKey: String? = null,
    var fingerprint: String? = null,
    var signPublicKey: String? = null,
    var avatarUpdatedAt: Long = 0,
    var signature: String = "",
) {
    val online: Boolean get() = System.currentTimeMillis() - lastSeen < 15000

    /** 稳定取色种子 */
    val avatarSeed: Int get() = id.hashCode()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("ip", ip); put("lastSeen", lastSeen)
    }
}

/** 一条聊天消息。水面与 Flutter 版字段一一对应（文件/回执字段先留空）。 */
data class ChatMessage(
    val id: String,
    val peerId: String,
    val fromName: String,
    val text: String,
    val ts: Long,
    val mine: Boolean,
    var pending: Boolean = false,
    var failed: Boolean = false,
    val fileName: String? = null,
    val fileSize: Long = 0L,
    val url: String? = null,
    var localPath: String? = null,
    var recalled: Boolean = false,
) {
    val isFile: Boolean get() = fileName != null
    val isImage: Boolean get() = fileName?.let { n ->
        val e = n.substringAfterLast('.', "").lowercase()
        e in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
    } == true

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("peerId", peerId); put("from", fromName)
        put("text", text); put("ts", ts); put("mine", mine)
        if (fileName != null) {
            put("fileName", fileName); put("fileSize", fileSize)
            put("url", url ?: ""); put("localPath", localPath ?: "")
        }
        if (recalled) put("recalled", true)
    }

    companion object {
        fun fromJson(o: JSONObject): ChatMessage = ChatMessage(
            id = o.optString("id"),
            peerId = o.optString("peerId"),
            fromName = o.optString("from"),
            text = o.optString("text"),
            ts = o.optLong("ts"),
            mine = o.optBoolean("mine"),
            pending = o.optBoolean("pending"),
            failed = o.optBoolean("failed"),
            fileName = o.optString("fileName").ifEmpty { null },
            fileSize = o.optLong("fileSize"),
            url = o.optString("url").ifEmpty { null },
            localPath = o.optString("localPath").ifEmpty { null },
            recalled = o.optBoolean("recalled"),
        )
    }
}
