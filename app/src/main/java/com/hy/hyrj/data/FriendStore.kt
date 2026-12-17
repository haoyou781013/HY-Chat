package com.hy.hyrj.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 已配对好友：绑定设备 id 与对方公钥（字段与 Flutter 版 friends.json 一致）。 */
data class Friend(
    val id: String,
    val name: String,
    val publicKey: String,
    val fingerprint: String,
    val signPublicKey: String = "",
    val addedAt: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("pk", publicKey)
        put("fp", fingerprint); put("spk", signPublicKey); put("at", addedAt)
    }

    companion object {
        fun fromJson(o: JSONObject): Friend? {
            val id = o.optString("id"); val pk = o.optString("pk")
            // 公钥交换（CryptoService）尚未迁移，允许空 pk 暂存；
            // Flutter 版要求 pk 非空，这里放宽以免重启丢好友。
            if (id.isEmpty()) return null
            return Friend(
                id = id,
                name = o.optString("name").ifBlank { id },
                publicKey = pk,
                fingerprint = o.optString("fp"),
                signPublicKey = o.optString("spk"),
                addedAt = o.optLong("at"),
            )
        }
    }
}

/** 好友表（持久化到 files/chat/friends.json，兼容 Flutter 版格式）。 */
object FriendStore {
    private val _friends = MutableStateFlow<List<Friend>>(emptyList())
    val friends: StateFlow<List<Friend>> = _friends
    private var file: File? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "chat/friends.json")
        file = f
        if (!f.isFile) return
        runCatching {
            val arr = JSONArray(f.readText())
            val list = mutableListOf<Friend>()
            for (i in 0 until arr.length()) {
                Friend.fromJson(arr.optJSONObject(i) ?: continue)?.let { list.add(it) }
            }
            _friends.value = list
        }
    }

    fun isFriend(id: String): Boolean = _friends.value.any { it.id == id }

    fun byId(id: String): Friend? = _friends.value.firstOrNull { it.id == id }

    fun add(friend: Friend) {
        val list = _friends.value.toMutableList()
        list.removeAll { it.id == friend.id }
        list.add(friend)
        _friends.value = list
        persist()
    }

    fun remove(id: String) {
        _friends.value = _friends.value.filterNot { it.id == id }
        persist()
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val arr = JSONArray()
            _friends.value.forEach { arr.put(it.toJson()) }
            f.writeText(arr.toString())
        }
    }
}
