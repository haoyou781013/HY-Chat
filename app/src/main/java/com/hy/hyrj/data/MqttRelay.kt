package com.hy.hyrj.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.io.File

/**
 * MQTT 公共中继（对齐 Flutter 版 mqtt_relay.dart）：
 * EMQX 公共 broker，每台设备订阅自己的 topic `hy-rj/v1/<deviceId>`，
 * 发送方 publish 到对方 topic（QoS 1）。payload 仍是端到端加密后的密文。
 */
object MqttRelay {
    private const val PREFIX = "hy-rj/v1/"
    private val endpoints = listOf(
        Triple("broker-cn.emqx.io", 1883, false),
        Triple("broker.emqx.io", 1883, false),
        Triple("broker-cn.emqx.io", 8883, true),
    )
    private var client: MqttClient? = null
    private var localId: String = ""
    private var ctx: Context? = null
    private var enabled = true

    private val _state = MutableStateFlow("未连接")
    val state: StateFlow<String> = _state

    /** 收到消息：(fromDeviceId, payload) */
    var onMessage: ((String, JSONObject) -> Unit)? = null

    fun loadPreference(c: Context) {
        ctx = c.applicationContext
        runCatching {
            val f = File(c.filesDir, "chat/chat_net.json")
            if (f.isFile) enabled = JSONObject(f.readText()).optBoolean("mqtt", true)
        }
    }

    fun isEnabled(): Boolean = enabled

    fun setEnabled(c: Context, v: Boolean) {
        enabled = v
        runCatching {
            val f = File(c.filesDir, "chat/chat_net.json")
            f.parentFile?.mkdirs()
            f.writeText(JSONObject().put("mqtt", v).toString())
        }
        if (v) start(localId) else stop()
    }

    fun start(deviceId: String) {
        if (!enabled || deviceId.isEmpty()) { _state.value = if (enabled) "等待启动" else "已关闭"; return }
        if (client?.isConnected == true && localId == deviceId) return
        localId = deviceId
        Thread {
            try {
                if (client?.isConnected == true) client?.disconnectForcibly()
                client?.close()
                client = null
                for ((host, port, secure) in endpoints) {
                    if (!enabled) return@Thread
                    try {
                        val c = MqttClient(
                            (if (secure) "ssl://" else "tcp://") + "$host:$port",
                            deviceId, MemoryPersistence(),
                        )
                        val opts = MqttConnectOptions().apply {
                            isAutomaticReconnect = true
                            isCleanSession = true
                            connectionTimeout = 8
                            keepAliveInterval = 30
                        }
                        c.setCallback(object : MqttCallbackExtended {
                            override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                                _state.value = "已连接"
                                runCatching { c.subscribe(PREFIX + deviceId, 1) }
                            }
                            override fun connectionLost(cause: Throwable?) { _state.value = "连接断开" }
                            override fun messageArrived(topic: String?, message: MqttMessage?) {
                                val raw = message?.payload?.toString(Charsets.UTF_8) ?: return
                                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
                                val from = obj.optString("dev")
                                onMessage?.invoke(from, obj)
                            }
                            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
                        })
                        c.connect(opts)
                        _state.value = "已连接"
                        runCatching { c.subscribe(PREFIX + deviceId, 1) }
                        client = c
                        return@Thread
                    } catch (t: Throwable) {
                        _state.value = "连接失败：${t.message?.take(60)}"
                    }
                }
            } catch (t: Throwable) {
                _state.value = "启动失败：${t.message?.take(60)}"
            }
        }.also { it.isDaemon = true }.start()
    }

    fun publish(peerId: String, payload: JSONObject): Boolean {
        val c = client ?: return false
        if (!c.isConnected) return false
        return runCatching {
            c.publish(PREFIX + peerId, MqttMessage(payload.toString().toByteArray()).apply { qos = 1 })
            true
        }.getOrDefault(false)
    }

    fun reconnect() {
        val id = localId
        stop()
        if (id.isNotEmpty()) start(id)
    }

    fun stop() {
        runCatching { if (client?.isConnected == true) client?.disconnectForcibly() }
        runCatching { client?.close() }
        client = null
        _state.value = "已关闭"
    }
}
