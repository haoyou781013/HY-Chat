package com.hy.hyrj.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 一条「已公开文件」记录：曾经分享过的源文件（同一路径只保留最新一条）。 */
data class SharedFile(
    val path: String,
    val name: String,
    val size: Long,
    val at: Long,
    val to: List<String>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("path", path); put("name", name); put("size", size); put("at", at)
        put("to", JSONArray(to))
    }
    companion object {
        fun fromJson(o: JSONObject): SharedFile = SharedFile(
            path = o.optString("path"), name = o.optString("name"),
            size = o.optLong("size"), at = o.optLong("at"),
            to = (0 until (o.optJSONArray("to")?.length() ?: 0)).map {
                o.optJSONArray("to")!!.optString(it)
            },
        )
    }
}

/** 已公开文件表：持久化到 chat/shared_files.json（与 Flutter 版 share_store 同结构）。 */
object ShareStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "chat/shared_files.json")

    fun load(ctx: Context): List<SharedFile> = runCatching {
        val f = file(ctx)
        if (!f.isFile) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(SharedFile::fromJson) }
            .filter { it.path.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun save(ctx: Context, list: List<SharedFile>) = runCatching {
        val f = file(ctx); f.parentFile?.mkdirs()
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        f.writeText(arr.toString())
    }

    fun record(ctx: Context, path: String, name: String, size: Long, peerId: String?): List<SharedFile> {
        val list = load(ctx).toMutableList()
        val i = list.indexOfFirst { it.path == path }
        val now = System.currentTimeMillis()
        if (i >= 0) {
            val old = list[i]
            list[i] = old.copy(size = size, at = now,
                to = if (peerId != null && !old.to.contains(peerId)) old.to + peerId else old.to)
        } else {
            list.add(0, SharedFile(path, name, size, now, listOfNotNull(peerId)))
        }
        save(ctx, list)
        return list
    }

    fun remove(ctx: Context, path: String): List<SharedFile> {
        val list = load(ctx).filterNot { it.path == path }
        save(ctx, list)
        return list
    }
}
