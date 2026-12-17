package com.hy.hyrj.data

import android.content.Context

/** 界面/后台开关的本地持久化。 */
object UiPrefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("hyrj_prefs", Context.MODE_PRIVATE)
    fun hideRecents(ctx: Context): Boolean = sp(ctx).getBoolean("hide_recents", false)
    fun setHideRecents(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("hide_recents", v).apply()
    fun keepAlive(ctx: Context): Boolean = sp(ctx).getBoolean("keep_alive", false)
    fun setKeepAlive(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("keep_alive", v).apply()
    fun btListen(ctx: Context): Boolean = sp(ctx).getBoolean("bt_listen", true)
    fun setBtListen(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("bt_listen", v).apply()
}
