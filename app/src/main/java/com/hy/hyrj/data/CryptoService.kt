package com.hy.hyrj.data

import android.content.Context
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 本机身份：X25519（加密协商）+ Ed25519（签名）。 */
data class ChatIdentity(
    val xPriv: X25519PrivateKeyParameters,
    val xPub: ByteArray,
    val sPriv: Ed25519PrivateKeyParameters,
    val sPub: ByteArray,
    val publicKey: String,
    val signPublicKey: String,
    val fingerprint: String,
)

/**
 * 端到端加密（与 Flutter 版 crypto_service.dart 完全互通）：
 *   X25519 协商 → HKDF-SHA256(salt="hy-rj-chat-v1", info="aes-gcm-256")
 *   → AES-256-GCM，载荷 = base64(nonce12 | cipher | mac16)
 * 身份文件 chat_identity.json 字段一致：priv/pub/spriv/spub（base64 原始字节）。
 */
object CryptoService {
    private const val INFO = "hy-rj-chat-v1"
    private const val HKDF_INFO = "aes-gcm-256"
    private var identity: ChatIdentity? = null
    private val sessionCache = HashMap<String, ByteArray>()
    private val rnd = SecureRandom()

    fun identity(ctx: Context): ChatIdentity {
        identity?.let { return it }
        val f = File(ctx.filesDir, "chat/chat_identity.json")
        if (f.isFile) {
            runCatching {
                val o = JSONObject(f.readText())
                val priv = b64d(o.optString("priv"))
                val spriv = o.optString("spriv")
                if (priv.size == 32 && spriv.isNotEmpty()) {
                    val xPub = X25519PrivateKeyParameters(priv, 0).generatePublicKey().encoded
                    val sPub = Ed25519PrivateKeyParameters(b64d(spriv), 0).generatePublicKey().encoded
                    val id = ChatIdentity(
                        xPriv = X25519PrivateKeyParameters(priv, 0),
                        xPub = xPub,
                        sPriv = Ed25519PrivateKeyParameters(b64d(spriv), 0),
                        sPub = sPub,
                        publicKey = b64(xPub),
                        signPublicKey = b64(sPub),
                        fingerprint = fingerprintOf(xPub),
                    )
                    identity = id
                    return id
                }
            }
        }
        val xSeed = ByteArray(32).also { rnd.nextBytes(it) }
        val sSeed = ByteArray(32).also { rnd.nextBytes(it) }
        val xPub = X25519PrivateKeyParameters(xSeed, 0).generatePublicKey().encoded
        val sPub = Ed25519PrivateKeyParameters(sSeed, 0).generatePublicKey().encoded
        val id = ChatIdentity(
            xPriv = X25519PrivateKeyParameters(xSeed, 0),
            xPub = xPub,
            sPriv = Ed25519PrivateKeyParameters(sSeed, 0),
            sPub = sPub,
            publicKey = b64(xPub),
            signPublicKey = b64(sPub),
            fingerprint = fingerprintOf(xPub),
        )
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(JSONObject().apply {
                put("priv", b64(xSeed)); put("pub", b64(id.xPub))
                put("spriv", b64(sSeed)); put("spub", b64(id.sPub))
            }.toString())
        }
        identity = id
        return id
    }

    fun sign(ctx: Context, data: String): String? = runCatching {
        val s = Ed25519Signer()
        s.init(true, identity(ctx).sPriv)
        val bytes = data.toByteArray()
        s.update(bytes, 0, bytes.size)
        b64(s.generateSignature())
    }.getOrNull()

    fun verify(signPublicKeyB64: String, data: String, signatureB64: String): Boolean =
        runCatching {
            val v = Ed25519Signer()
            v.init(false, Ed25519PublicKeyParameters(b64d(signPublicKeyB64), 0))
            val bytes = data.toByteArray()
            v.update(bytes, 0, bytes.size)
            v.verifySignature(b64d(signatureB64))
        }.getOrDefault(false)

    /** 公钥短指纹：SHA-256 前 3 字节，大写十六进制。 */
    fun fingerprintOf(pub: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(pub)
        return d.take(3).joinToString("") { "%02X".format(it) }
    }

    private fun sessionKey(ctx: Context, peerPubB64: String): ByteArray {
        sessionCache[peerPubB64]?.let { return it }
        val id = identity(ctx)
        val peerPub = X25519PublicKeyParameters(b64d(peerPubB64), 0)
        val agree = X25519Agreement()
        agree.init(id.xPriv)
        val shared = ByteArray(agree.agreementSize)
        agree.calculateAgreement(peerPub, shared, 0)
        val hkdf = HKDFBytesGenerator(SHA256Digest())
        hkdf.init(HKDFParameters(shared, INFO.toByteArray(), HKDF_INFO.toByteArray()))
        val out = ByteArray(32)
        hkdf.generateBytes(out, 0, out.size)
        sessionCache[peerPubB64] = out
        return out
    }

    /** 加密：base64(nonce|cipher|mac)，与 Flutter 版一致。 */
    fun encryptText(ctx: Context, peerPubB64: String, plain: String): String? = runCatching {
        val key = sessionKey(ctx, peerPubB64)
        val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        val enc = cipher.doFinal(plain.toByteArray())
        b64(nonce + enc)
    }.getOrNull()

    fun decryptText(ctx: Context, peerPubB64: String, payloadB64: String): String? = runCatching {
        val key = sessionKey(ctx, peerPubB64)
        val raw = b64d(payloadB64)
        if (raw.size < 12 + 16) return null
        val nonce = raw.copyOfRange(0, 12)
        val rest = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        String(cipher.doFinal(rest))
    }.getOrNull()

    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun b64d(s: String): ByteArray = Base64.getDecoder().decode(s)
}
