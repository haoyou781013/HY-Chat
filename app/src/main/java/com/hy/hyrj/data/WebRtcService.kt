package com.hy.hyrj.data

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

/**
 * WebRTC 屏幕分享（对齐 Flutter 版 webrtc_service.dart）：
 * 信令走聊天的 UDP 单播通道（webrtc_offer / webrtc_answer / webrtc_ice），局域网直连不需要 STUN/TURN。
 * 发送方：MediaProjection（ScreenCapturerAndroid）→ offer；接收方：offer → answer → onTrack → 渲染。
 */
object WebRtcService {
    val state = MutableStateFlow("空闲")
    var onRemoteTrack: ((VideoTrack) -> Unit)? = null
    @Volatile var eglContext: EglBase.Context? = null
    @Volatile var remoteTrack: VideoTrack? = null

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var videoSource: VideoSource? = null
    private var localTrack: VideoTrack? = null
    private var helper: SurfaceTextureHelper? = null
    private var signalPeer: ChatPeer? = null

    private fun ensure(ctx: Context) {
        if (factory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext)
                .createInitializationOptions()
        )
        eglBase = EglBase.create()
        eglContext = eglBase!!.eglBaseContext
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglContext))
            .createPeerConnectionFactory()
    }

    private open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(e: String?) {}
        override fun onSetFailure(e: String?) {}
    }

    private fun newPc(ctx: Context): PeerConnection {
        val cfg = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val svc = ChatService.get(ctx)
        return factory!!.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                val c = candidate ?: return
                val peer = signalPeer ?: return
                svc.sendSignal(peer, "webrtc_ice", JSONObject().apply {
                    put("candidate", c.sdp)
                    put("sdpMid", c.sdpMid)
                    put("sdpMLineIndex", c.sdpMLineIndex)
                })
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    remoteTrack = track
                    state.value = "已连接（对方屏幕）"
                    onRemoteTrack?.invoke(track)
                }
            }
        })!!
    }

    /** 发送方：开始屏幕分享并发出 offer（screenIntent 来自 MediaProjectionManager）。 */
    fun startShare(ctx: Context, peer: ChatPeer, screenIntent: Intent) {
        ensure(ctx)
        stopInternal()
        signalPeer = peer
        state.value = "正在启动屏幕捕获…"
        val svc = ChatService.get(ctx)
        try {
            val c = ScreenCapturerAndroid(screenIntent, object : MediaProjection.Callback() {
                override fun onStop() { stop() }
            })
            val vs = factory!!.createVideoSource(false)
            val h = SurfaceTextureHelper.create("hg-capture", eglContext)
            c.initialize(h, ctx.applicationContext, vs.capturerObserver)
            c.startCapture(1280, 720, 30)
            capturer = c; videoSource = vs; helper = h
            val lt = factory!!.createVideoTrack("screen", vs)
            localTrack = lt
            val conn = newPc(ctx)
            pc = conn
            conn.addTrack(lt, listOf("screen"))
            conn.createOffer(object : SdpAdapter() {
                override fun onCreateSuccess(desc: SessionDescription?) {
                    if (desc == null) return
                    conn.setLocalDescription(SdpAdapter(), desc)
                    svc.sendSignal(peer, "webrtc_offer", JSONObject().apply {
                        put("sdp", desc.description)
                        put("type", desc.type.canonicalForm())
                    })
                    state.value = "已发送 offer，等待对方…"
                }
            }, MediaConstraints())
        } catch (t: Throwable) {
            state.value = "启动失败：${t.message}"
        }
    }

    /** 收到信令（webrtc_offer / webrtc_answer / webrtc_ice）。 */
    fun onSignal(ctx: Context, ip: String, type: String, obj: JSONObject) {
        ensure(ctx)
        val svc = ChatService.get(ctx)
        when (type) {
            "webrtc_offer" -> {
                stopInternal()
                signalPeer = svc.peers.value.firstOrNull { it.ip == ip }
                val conn = newPc(ctx)
                pc = conn
                state.value = "收到 offer，正在应答…"
                conn.setRemoteDescription(
                    SdpAdapter(),
                    SessionDescription(SessionDescription.Type.OFFER, obj.optString("sdp")),
                )
                conn.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        if (desc == null) return
                        conn.setLocalDescription(SdpAdapter(), desc)
                        signalPeer?.let {
                            svc.sendSignal(it, "webrtc_answer", JSONObject().apply {
                                put("sdp", desc.description)
                                put("type", desc.type.canonicalForm())
                            })
                        }
                        state.value = "已应答，等待画面…"
                    }
                }, MediaConstraints())
            }
            "webrtc_answer" -> {
                pc?.setRemoteDescription(
                    SdpAdapter(),
                    SessionDescription(SessionDescription.Type.ANSWER, obj.optString("sdp")),
                )
                state.value = "已收到 answer"
            }
            "webrtc_ice" -> {
                val c = IceCandidate(
                    obj.optString("sdpMid"), obj.optInt("sdpMLineIndex"), obj.optString("candidate"),
                )
                pc?.addIceCandidate(c)
            }
        }
    }

    fun stop() {
        stopInternal()
        state.value = "空闲"
    }

    private fun stopInternal() {
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }; capturer = null
        runCatching { localTrack?.dispose() }; localTrack = null
        runCatching { videoSource?.dispose() }; videoSource = null
        runCatching { helper?.dispose() }; helper = null
        runCatching { pc?.close() }; pc = null
        remoteTrack = null
        signalPeer = null
    }
}
