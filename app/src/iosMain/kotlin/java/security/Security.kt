// طبقة توافق iOS: SHA-256 (CommonCrypto) والتحقق من توقيع ECDSA P-256 (Security.framework)
package java.security

import kotlinx.cinterop.*
import platform.CoreCrypto.*
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.*
import java.net.toNSData

class MessageDigest private constructor(private val alg: String) {
    private val buf = java.io.ByteArrayOutputStream()
    fun update(b: ByteArray) = buf.write(b)
    fun update(b: ByteArray, off: Int, len: Int) = buf.write(b, off, len)
    fun digest(b: ByteArray): ByteArray { update(b); return digest() }
    fun digest(): ByteArray {
        val data = buf.toByteArray()
        buf.reset()
        val isMd5 = alg.equals("MD5", true)
        val isSha1 = alg.equals("SHA-1", true) || alg.equals("SHA1", true)
        val out = UByteArray(if (isMd5) 16 else if (isSha1) 20 else 32)
        out.usePinned { o ->
            data.usePinned { d ->
                val p = if (data.isEmpty()) null else d.addressOf(0)
                when {
                    isMd5 -> CC_MD5(p, data.size.toUInt(), o.addressOf(0))
                    isSha1 -> CC_SHA1(p, data.size.toUInt(), o.addressOf(0))
                    else -> CC_SHA256(p, data.size.toUInt(), o.addressOf(0))
                }
            }
        }
        return out.asByteArray()
    }
    companion object { fun getInstance(alg: String) = MessageDigest(alg) }
}

interface Key
interface PublicKey : Key { val raw: ByteArray }

class KeyFactory private constructor() {
    fun generatePublic(spec: java.security.spec.X509EncodedKeySpec): PublicKey = object : PublicKey {
        // مفتاح SPKI لـ P-256: آخر 65 بايت هي النقطة 04||X||Y التي يقبلها SecKeyCreateWithData
        override val raw = spec.encoded.copyOfRange(spec.encoded.size - 65, spec.encoded.size)
    }
    companion object { fun getInstance(alg: String) = KeyFactory() }
}

class Signature private constructor() {
    private var key: PublicKey? = null
    private val buf = java.io.ByteArrayOutputStream()
    fun initVerify(k: PublicKey) { key = k; buf.reset() }
    fun update(b: ByteArray) = buf.write(b)
    @Suppress("UNCHECKED_CAST")
    fun verify(sigDer: ByteArray): Boolean = memScoped {
        val k = key ?: return false
        val attrs = mapOf<Any?, Any?>(
            kSecAttrKeyType to kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeyClass to kSecAttrKeyClassPublic,
        ) as Map<Any?, *>
        val nsAttrs = (attrs as NSDictionary)
        val cfKey = SecKeyCreateWithData(CFBridgingRetain(k.raw.toNSData()) as CFDataRef?, CFBridgingRetain(nsAttrs) as CFDictionaryRef?, null)
            ?: return false
        val ok = SecKeyVerifySignature(
            cfKey, kSecKeyAlgorithmECDSASignatureMessageX962SHA256,
            CFBridgingRetain(buf.toByteArray().toNSData()) as CFDataRef?,
            CFBridgingRetain(sigDer.toNSData()) as CFDataRef?, null,
        )
        ok
    }
    companion object { fun getInstance(alg: String) = Signature() }
}

class SecureRandom { fun nextBytes(b: ByteArray) { for (i in b.indices) b[i] = kotlin.random.Random.nextInt().toByte() } }
